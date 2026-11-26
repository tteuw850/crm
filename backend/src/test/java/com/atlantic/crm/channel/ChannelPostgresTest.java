package com.atlantic.crm.channel;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;
import static com.atlantic.crm.channel.ChannelModel.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class ChannelPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine")
        .withDatabaseName("channel_a203_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-01-15T12:00:00Z"),ZoneOffset.UTC);
    static final UUID A=id(1),B=id(2),OWNER=id(11),OTHER=id(14),MANAGER=id(15);
    static final UUID OFFICIAL=id(21),PERSONAL=id(22),INSTAGRAM=id(23);
    static final UUID MASTER_ROLE=id(81),SELLER_ROLE=id(82),MANAGER_ROLE=id(83);
    static UUID id(int n) { return UUID.fromString(String.format("00000000-0000-4000-8000-%012d",n)); }
    JdbcTemplate jdbc;
    DataSourceTransactionManager manager;
    ChannelRepository repo;
    ChannelService service;
    Principal current;
    boolean personalRead=true,personalManage=true,failAudit=false;
    static JsonNode fixtures;
    @BeforeAll static void fixture() throws Exception {
        fixtures=JSON.readTree(Files.readString(Path.of("..","docs","qa","ATTENDANCE-FIXTURES.json")));
        assertThat(fixtures.get("fixtureVersion").asInt()).isEqualTo(1);
        assertThat(fixtures.get("synthetic").asBoolean()).isTrue();
        assertThat(fixtures.get("clock").get("epoch").asText()).isEqualTo(CLOCK.instant().toString());
    }
    @BeforeEach void reset() {
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/channel_a203_test"))
            throw new IllegalStateException("Disposable PostgreSQL required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        jdbc=new JdbcTemplate(ds); manager=new DataSourceTransactionManager(ds); repo=new ChannelRepository(jdbc);
        jdbc.execute("""
            drop table if exists channel_identities,channel_teams,channels,channel_test_receipts,channel_test_audit,
            team_members,seller_profiles,role_permissions,permissions,user_roles,roles,teams,users cascade;
            create table users(id uuid primary key,status text not null,authz_version bigint not null,password_hash text);
            create table roles(id uuid primary key,code text unique not null,active boolean not null);
            create table user_roles(user_id uuid references users,role_id uuid references roles,revoked_at timestamptz);
            create table permissions(id uuid primary key,code text unique not null);
            create table role_permissions(role_id uuid references roles,permission_id uuid references permissions,revoked_at timestamptz);
            create table teams(id uuid primary key,active boolean not null);
            create table team_members(team_id uuid references teams,user_id uuid references users,left_at timestamptz);
            create table seller_profiles(user_id uuid references users,active boolean not null);
            create table channels(id uuid primary key,kind text not null,label varchar(120) not null,mode text not null,
                state text not null,owner_user_id uuid references users,version bigint not null,
                created_at timestamptz not null,updated_at timestamptz not null,
                check((kind='WHATSAPP_PERSONAL')=(owner_user_id is not null)),
                check(kind in ('WHATSAPP_OFFICIAL','WHATSAPP_PERSONAL','INSTAGRAM')),
                check(mode in ('FAKE','SANDBOX','DISABLED')),check(state in ('ENABLED','DISABLED','UNAVAILABLE')),check(version>=0));
            create table channel_teams(channel_id uuid references channels,team_id uuid references teams,primary key(channel_id,team_id));
            create table channel_identities(id uuid primary key,channel_id uuid references channels,external_identity_ref text not null,
                contact_id uuid,normalized_phone text,display_name text,unique(channel_id,external_identity_ref));
            create table channel_test_receipts(principal_id uuid,method text,route text,idem_key text,hash text not null,status integer,body text,
                primary key(principal_id,method,route,idem_key));
            create table channel_test_audit(actor uuid,action text,target uuid,outcome text,reason text,correlation uuid not null);
            """);
        jdbc.update("insert into teams values (?,true),(?,true)",A,B);
        jdbc.update("insert into roles values (?,'MASTER',true),(?,'SELLER_INTERNAL',true),(?,'SUPERVISOR',true)",MASTER_ROLE,SELLER_ROLE,MANAGER_ROLE);
        seedActor(OWNER,A,SELLER_ROLE);seedActor(OTHER,B,SELLER_ROLE);seedActor(MANAGER,A,MANAGER_ROLE);
        for(String c:List.of("channel.read","channel.manage","channel.personal.access")) {
            UUID permission=UUID.randomUUID();jdbc.update("insert into permissions values (?,?)",permission,c);
            for(UUID role:List.of(SELLER_ROLE,MANAGER_ROLE))jdbc.update("insert into role_permissions values (?,?,null)",role,permission);
        }
        current=new Principal(MANAGER,0);
        var access=new JdbcChannelAccess(jdbc,(p,caps,teams)->{
            boolean own=p.userId().equals(OWNER);
            boolean mgr=p.userId().equals(MANAGER);
            return new ChannelAccess.Scope(caps,teams,own||mgr&&personalRead?Set.of(OWNER):Set.of(),
                own||mgr&&personalManage?Set.of(OWNER):Set.of());
        });
        Sessions sessions=new Sessions() {
            public Principal current(){return ChannelPostgresTest.this.current;}
            public void revokeAll(UUID userId,String reason,Instant now){throw new UnsupportedOperationException();}
        };
        Idempotency receipts=this::testReceipt;
        Audit audit=new Audit() {
            public void success(Event e) {
                if(failAudit)throw new IllegalStateException("fixture rollback");
                writeAudit(e);
            }
            public void deniedOrFailed(Event e) {
                assertThat(e.targetId()).isNull();assertThat(e.protectedMetadata()).isEmpty();writeAudit(e);
            }
        };
        service=new ChannelService(repo,access,sessions,receipts,audit,new IdentityCursor(new byte[32]),CLOCK,JSON,manager);
        Map<String,UUID> refs=new HashMap<>();
        for(JsonNode x:fixtures.get("seed").get("teams"))refs.put(x.get("ref").asText(),UUID.fromString(x.get("id").asText()));
        for(JsonNode x:fixtures.get("seed").get("actors"))refs.put(x.get("ref").asText(),UUID.fromString(x.get("id").asText()));
        new TransactionTemplate(manager).executeWithoutResult(tx->{
            for(JsonNode x:fixtures.get("seed").get("channels")) {
                UUID id=UUID.fromString(x.get("id").asText());
                refs.put(x.get("ref").asText(),id);
                repo.insert(new Channel(id,Kind.valueOf(x.get("kind").asText()),"fixture: "+x.get("ref").asText(),
                    Mode.FAKE,State.ENABLED,List.of(refs.get(x.get("teamRef").asText())),
                    x.has("ownerRef")?refs.get(x.get("ownerRef").asText()):null,0,CLOCK.instant(),CLOCK.instant()));
            }
        });
        for(JsonNode x:fixtures.get("seed").get("identities"))
            jdbc.update("insert into channel_identities(id,channel_id,external_identity_ref) values (?,?,?)",
                UUID.fromString(x.get("id").asText()),refs.get(x.get("channelRef").asText()),x.get("externalIdentityRef").asText());
    }
    void seedActor(UUID user,UUID team,UUID role) {
        jdbc.update("insert into users values (?,'ACTIVE',0,?)",user,"$argon2id$fixture-not-a-credential");
        jdbc.update("insert into user_roles values (?,?,null)",user,role);
        jdbc.update("insert into team_members values (?,?,null)",team,user);
        if(role.equals(SELLER_ROLE))jdbc.update("insert into seller_profiles values (?,true)",user);
    }
    void writeAudit(Event e) {
        jdbc.update("insert into channel_test_audit values (?,?,?,?,?,?)",e.actorId(),e.action(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId());
    }
    // Test-only ports: no replacement for A108 production adapters. The identity invariant
    // lock serializes these transactions; receipt and audit participate in the business commit.
    Receipt testReceipt(Key k,String hash,Instant now,Supplier<Receipt> work) {
        Object[] args={k.principalId(),k.method(),k.route(),k.key()};
        String where=" where principal_id=? and method=? and route=? and idem_key=?";
        var old=jdbc.query("select hash,status,body from channel_test_receipts"+where,
            (rs,n)->Map.entry(rs.getString(1),new Receipt(rs.getInt(2),rs.getString(3))),args);
        if(!old.isEmpty()) {
            var entry=old.getFirst();
            if(!entry.getKey().equals(hash))throw new IdentityException(409,"IDEMPOTENCY_CONFLICT");
            return entry.getValue();
        }
        Receipt r=work.get();
        jdbc.update("insert into channel_test_receipts values (?,?,?,?,?,?,?)",k.principalId(),k.method(),k.route(),k.key(),hash,r.status(),r.json());
        return r;
    }
    int count(String table){return jdbc.queryForObject("select count(*) from "+table,Integer.class);}
    Create createInput(Kind kind,List<UUID> teams,UUID owner) {return new Create(kind,"fixture: created",teams,owner);}
    Channel view(Receipt r){return JSON.readValue(r.json(),Channel.class);}
    void status(int expected,Runnable action) {assertThat(assertThrows(IdentityException.class,action::run).status()).isEqualTo(expected);}
    @Test void fixtureF01VisibilityAndPhoneOptional() {
        var f=fixtures.get("cases").get(0);
        assertThat(f.get("id").asText()).isEqualTo("F01");
        assertThat(service.list(null,50,null).items()).extracting(Channel::id).containsExactly(OFFICIAL,PERSONAL);
        current=new Principal(OTHER,0);
        assertThat(service.list(null,50,null).items()).extracting(Channel::id).containsExactly(INSTAGRAM);
        var identity=new TransactionTemplate(manager).execute(tx->repo.identity(INSTAGRAM,"fake-contact-b").orElseThrow());
        assertThat(identity.normalizedPhone()).isNull();
        assertThat(identity.contactId()).isNull();
    }
    @Test void anonymousAndForeignResourceDenied() {
        current=null;status(401,()->service.get(OFFICIAL));
        current=new Principal(OTHER,0);status(404,()->service.get(OFFICIAL));
        status(404,()->service.patch(OFFICIAL,new Patch(0,"fixture",null,null),"foreign"));
        assertThat(count("channel_test_receipts")).isZero();
        assertThat(count("channel_test_audit")).isEqualTo(3);
    }
    @Test void personalGrantRequiredEvenWithinTeam() {
        personalRead=false;status(404,()->service.get(PERSONAL));
        assertThat(service.list(null,50,null).items()).extracting(Channel::id).containsExactly(OFFICIAL);
        personalRead=true;personalManage=false;
        assertThat(service.get(PERSONAL).id()).isEqualTo(PERSONAL);
        status(403,()->service.patch(PERSONAL,new Patch(0,"fixture",null,null),"personal-edit"));
        current=new Principal(OWNER,0);
        assertThat(view(service.patch(PERSONAL,new Patch(0,"fixture: owner",null,null),"own-edit")).version()).isEqualTo(1);
    }
    @Test void createAndReplayThenHashConflict() {
        var input=createInput(Kind.INSTAGRAM,List.of(A),null);
        Receipt created=service.create(input,"create");
        assertThat(created.status()).isEqualTo(201);
        Channel c=view(created);
        assertThat(c.mode()).isEqualTo(Mode.FAKE);
        assertThat(c.state()).isEqualTo(State.ENABLED);
        assertThat(c.version()).isZero();
        assertThat(service.create(input,"create")).isEqualTo(created);
        status(409,()->service.create(new Create(Kind.INSTAGRAM,"fixture: different",List.of(A),null),"create"));
        assertThat(count("channels")).isEqualTo(4);
        assertThat(count("channel_test_receipts")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from channel_test_audit where outcome='SUCCESS'",Integer.class)).isEqualTo(1);
    }
    @Test void versionReplayAndUnavailableState() {
        Patch patch=new Patch(0,null,null,State.UNAVAILABLE);
        Receipt first=service.patch(OFFICIAL,patch,"patch");
        assertThat(view(first).state()).isEqualTo(State.UNAVAILABLE);
        assertThat(view(first).sendAvailable()).isFalse();
        assertThat(service.patch(OFFICIAL,patch,"patch")).isEqualTo(first);
        status(409,()->service.patch(OFFICIAL,patch,"new-key"));
        assertThat(view(service.patch(OFFICIAL,new Patch(1,null,null,State.DISABLED),"disable")).version()).isEqualTo(2);
        assertThat(service.get(OFFICIAL).state()).isEqualTo(State.DISABLED);
    }
    @Test void auditFailureRollsBackEffectAndReceipt() {
        failAudit=true;
        status(503,()->service.create(createInput(Kind.WHATSAPP_OFFICIAL,List.of(A),null),"rollback"));
        assertThat(count("channels")).isEqualTo(3);
        assertThat(count("channel_test_receipts")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from channel_test_audit where outcome='FAILURE'",Integer.class)).isEqualTo(1);
        failAudit=false;assertThat(service.create(createInput(Kind.WHATSAPP_OFFICIAL,List.of(A),null),"rollback").status()).isEqualTo(201);
    }
    @Test void receiptCannotExposePreviousScope() {
        var input=createInput(Kind.WHATSAPP_PERSONAL,List.of(A),OWNER);
        service.create(input,"personal");
        personalRead=false;
        status(403,()->service.create(input,"personal"));
        personalRead=true;
        jdbc.update("update users set authz_version=1 where id=?",MANAGER);
        status(401,()->service.create(input,"personal"));
        assertThat(count("channels")).isEqualTo(4);
    }
    @Test void invalidTeamOwnerAndInputRejected() {
        status(404,()->service.create(createInput(Kind.INSTAGRAM,List.of(B),null),"foreign-team"));
        status(400,()->service.create(createInput(Kind.WHATSAPP_PERSONAL,List.of(A),null),"missing-owner"));
        status(400,()->service.create(createInput(Kind.INSTAGRAM,List.of(A),OWNER),"wrong-owner"));
        status(400,()->service.create(createInput(Kind.INSTAGRAM,List.of(A,A),null),"duplicate-team"));
        status(400,()->service.create(createInput(Kind.INSTAGRAM,List.of(A),null),null));
        jdbc.update("update seller_profiles set active=false where user_id=?",OWNER);
        status(404,()->service.create(createInput(Kind.WHATSAPP_PERSONAL,List.of(A),OWNER),"inactive-owner"));
        assertThat(count("channels")).isEqualTo(3);
    }
    @Test void signedCursorScopedToPrincipalFiltersAndGrants() {
        Page first=service.list(null,1,null);
        assertThat(first.items()).extracting(Channel::id).containsExactly(OFFICIAL);
        assertThat(service.list(null,1,first.nextCursor()).items()).extracting(Channel::id).containsExactly(PERSONAL);
        status(400,()->service.list(Kind.INSTAGRAM,1,first.nextCursor()));
        current=new Principal(OTHER,0);status(400,()->service.list(null,1,first.nextCursor()));
        current=new Principal(MANAGER,0);personalRead=false;status(400,()->service.list(null,1,first.nextCursor()));
    }
    @Test void noChannelCapabilityNoRoleImplicitGrant() {
        jdbc.update("update role_permissions set revoked_at=? where role_id=?",Timestamp.from(CLOCK.instant()),MANAGER_ROLE);
        status(403,()->service.list(null,50,null));
        status(404,()->service.get(OFFICIAL));
    }
    @Test void isolatedMvcContractRejectsPrivilegeAndProviderFields() throws Exception {
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new ChannelController(service)).build();
        var post=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/channels");
        String body=JSON.writeValueAsString(Map.of("kind","INSTAGRAM","label","fixture","teamIds",List.of(A),"role","MASTER"));
        mvc.perform(post.contentType("application/json").header("Idempotency-Key","mvc-invalid").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        String valid=JSON.writeValueAsString(Map.of("kind","INSTAGRAM","label","fixture","teamIds",List.of(A)));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/channels")
                .contentType("application/json").header("Idempotency-Key","mvc-valid").content(valid))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/v1/channels/"+OFFICIAL)
                .contentType("application/json").header("Idempotency-Key","mvc-mode").content(JSON.writeValueAsString(Map.of("expectedVersion",0,"mode","SANDBOX"))))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        assertThat(count("channels")).isEqualTo(4);
    }
}

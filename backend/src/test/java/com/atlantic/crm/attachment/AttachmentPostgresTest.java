package com.atlantic.crm.attachment;
import com.atlantic.crm.channel.*;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import com.atlantic.crm.conversation.ConversationModel.ChannelRef;
import com.atlantic.crm.conversation.ConversationModel.Action;
import com.atlantic.crm.conversation.ConversationPolicy;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.io.*;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.atlantic.crm.attachment.AttachmentModel.*;
import static com.atlantic.crm.attachment.AttachmentPorts.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class AttachmentPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("attachment_a206_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-01-15T12:00:00Z"),ZoneOffset.UTC);
    static final AtomicInteger SCHEMA=new AtomicInteger();
    static UUID id(int n){return UUID.fromString(String.format("00000000-0000-4000-8000-%012d",n));}
    static final UUID A=id(1),B=id(2),OWNER=id(11),AGENT2=id(12),OTHER=id(14),MANAGER=id(15);
    static final UUID OFFICIAL=id(21),PERSONAL=id(22),INSTAGRAM=id(23),I1=id(31),IP=id(32),I2=id(33),C1=id(41),CP=id(43),C2=id(42),E1=id(91),EP=id(92),E2=id(93);
    static final UUID MASTER_ROLE=id(81),SELLER_ROLE=id(82),MANAGER_ROLE=id(83);
    static final List<String> CAPS=List.of("channel.read","channel.personal.access","conversation.read","message.read","message.send","attachment.create","attachment.read");
    static JsonNode fixtures;
    JdbcTemplate jdbc;DataSourceTransactionManager tm;AttachmentService service;
    final ThreadLocal<Principal> principal=new ThreadLocal<>();
    volatile boolean personal=true,approve=true,approvedRules=true,failAudit=false;
    volatile Verdict verdict=Verdict.CLEAN;
    volatile ConversationPolicy.ReadScope read=ConversationPolicy.ReadScope.TEAM;
    AtomicInteger reads=new AtomicInteger(),scans=new AtomicInteger();
    byte[] png;
    @BeforeAll static void loadFixture()throws Exception{
        fixtures=JSON.readTree(Files.readString(Path.of("..","docs","qa","ATTENDANCE-FIXTURES.json")));
        assertThat(fixtures.get("fixtureVersion").asInt()).isEqualTo(1);
        assertThat(fixtures.get("synthetic").asBoolean()).isTrue();
    }
    @BeforeEach void reset(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/attachment_a206_test"))throw new IllegalStateException("Disposable PG required");
        var admin=new JdbcTemplate(new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()));
        String schema="a206_case_"+SCHEMA.incrementAndGet();admin.execute("create schema "+schema);
        var ds=new DriverManagerDataSource(DB.getJdbcUrl()+(DB.getJdbcUrl().contains("?")?"&":"?")+"currentSchema="+schema,DB.getUsername(),DB.getPassword());
        jdbc=new JdbcTemplate(ds);tm=new DataSourceTransactionManager(ds);AttachmentTestSchema.create(jdbc);
        Map<String,UUID> refs=new HashMap<>();
        for(JsonNode n:fixtures.get("seed").get("teams")){
            UUID t=UUID.fromString(n.get("id").asText());refs.put(n.get("ref").asText(),t);jdbc.update("insert into teams values (?,true)",t);
        }
        jdbc.update("insert into roles values (?,'MASTER',true),(?,'SELLER_INTERNAL',true),(?,'SUPERVISOR',true)",MASTER_ROLE,SELLER_ROLE,MANAGER_ROLE);
        for(JsonNode n:fixtures.get("seed").get("actors")){
            UUID u=UUID.fromString(n.get("id").asText());refs.put(n.get("ref").asText(),u);
            UUID role=u.equals(MANAGER)?MANAGER_ROLE:SELLER_ROLE;
            jdbc.update("insert into users values (?,'ACTIVE',0,?)",u,"$argon2id$fixture-only");
            jdbc.update("insert into user_roles values (?,?,null)",u,role);
            jdbc.update("insert into team_members values (?,?,null)",refs.get(n.get("teamRef").asText()),u);
            if(role.equals(SELLER_ROLE))jdbc.update("insert into seller_profiles values (?,true)",u);
        }
        for(String cap:CAPS){
            UUID p=UUID.randomUUID();jdbc.update("insert into permissions values (?,?)",p,cap);
            for(UUID role:List.of(SELLER_ROLE,MANAGER_ROLE))jdbc.update("insert into role_permissions values (?,?,null)",role,p);
        }
        for(JsonNode n:fixtures.get("seed").get("channels")){
            UUID ch=UUID.fromString(n.get("id").asText());refs.put(n.get("ref").asText(),ch);
            jdbc.update("insert into channels(id,kind,mode,owner_user_id) values (?,?,?,?)",ch,n.get("kind").asText(),n.get("mode").asText(),
                n.has("ownerRef")?refs.get(n.get("ownerRef").asText()):null);
            jdbc.update("insert into channel_teams values (?,?)",ch,refs.get(n.get("teamRef").asText()));
        }
        seed(C1,OFFICIAL,I1,A,OWNER,E1);seed(CP,PERSONAL,IP,A,OWNER,EP);seed(C2,INSTAGRAM,I2,B,OTHER,E2);
        as(OWNER);png=AttachmentValidationTest.png(2,2);
        ChannelAccess access=new JdbcChannelAccess(jdbc,(p,caps,teams)->{
            Set<UUID> owners=personal&&(p.userId().equals(OWNER)||p.userId().equals(MANAGER))?Set.of(OWNER):Set.of();
            return new ChannelAccess.Scope(caps,teams,owners,p.userId().equals(OWNER)?owners:Set.of());
        });
        ConversationPolicy conversationPolicy=new ConversationPolicy(){
            public ReadScope readScope(Principal p,ChannelAccess.Scope scope){return approve?read:ReadScope.NONE;}
            public boolean approved(Principal p,String cap,Conversation c){return approve;}
            public boolean personalAction(Principal p,Action a,ChannelRef ch){return p.userId().equals(ch.owner());}
            public boolean eligible(Principal p,UUID candidate,UUID team,ChannelRef ch){return approve;}
            public boolean contactVisible(Principal p,UUID contact,UUID team){return approve;}
        };
        Sessions sessions=new Sessions(){
            public Principal current(){return principal.get();}
            public void revokeAll(UUID user,String reason,Instant now){throw new UnsupportedOperationException();}
        };
        Audit audit=new Audit(){
            public void success(Event e){if(failAudit)throw new IllegalStateException("fixture failure");record(e);}
            public void deniedOrFailed(Event e){assertThat(e.targetId()).isNull();assertThat(e.protectedMetadata()).isEmpty();record(e);}
        };
        PrivateStorage storage=new PrivateStorage(){
            public void put(UUID id,byte[] bytes){jdbc.update("insert into attachment_test_storage values (?,?)",id,bytes);}
            public Optional<byte[]> get(UUID id,long maxBytes){reads.incrementAndGet();return jdbc.query("select bytes from attachment_test_storage where id=? and octet_length(bytes)<=?",(r,n)->r.getBytes(1),id,maxBytes).stream().findFirst();}
        };
        Policy policy=new Policy(){
            public boolean create(Principal p,Conversation c){return approve;}
            public boolean read(Principal p,Conversation c,Stored a){return approve;}
            public boolean link(Principal p,Conversation c,Stored a,UUID m){return approve;}
            public Optional<Rules> rules(Principal p,Conversation c){return approvedRules?Optional.of(AttachmentValidationTest.rules(1024)):Optional.empty();}
        };
        service=new AttachmentService(new AttachmentRepository(jdbc),access,conversationPolicy,(p,c)->approve,
            policy,sessions,audit,this::receipt,storage,new PngContentInspector(100),
            (bytes,mime)->{scans.incrementAndGet();return verdict;},JSON,CLOCK,tm);
    }
    void seed(UUID conv,UUID channel,UUID identity,UUID team,UUID assignee,UUID ep){
        Timestamp t=Timestamp.from(CLOCK.instant());
        jdbc.update("insert into conversations values (?,?,?,null,null,?,?,'IN_PROGRESS',0,?,?,?,?,null,null,null)",conv,channel,identity,team,assignee,ep,t,t,t);
    }
    void as(UUID actor){if(actor==null)principal.remove();else principal.set(new Principal(actor,0));}
    @AfterEach void clear(){principal.remove();}
    void record(Event e){jdbc.update("insert into attachment_test_audit values (?,?,?,?,?,?)",e.actorId(),e.action(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId());}
    Receipt receipt(Key k,String hash,Instant now,Supplier<Receipt> effect){
        var rows=jdbc.query("select hash,status,body from attachment_test_receipts where principal_id=? and method=? and route=? and idem_key=?",
            (r,n)->Map.entry(r.getString(1),new Receipt(r.getInt(2),r.getString(3))),k.principalId(),k.method(),k.route(),k.key());
        if(!rows.isEmpty()){
            if(!rows.getFirst().getKey().equals(hash))throw new IdentityException(409,"IDEMPOTENCY_CONFLICT");
            return rows.getFirst().getValue();
        }
        Receipt r=effect.get();
        jdbc.update("insert into attachment_test_receipts values (?,?,?,?,?,?,?)",k.principalId(),k.method(),k.route(),k.key(),hash,r.status(),r.json());
        return r;
    }
    int count(String table){return jdbc.queryForObject("select count(*) from "+table,Integer.class);}
    void status(int code,Runnable task){assertThat(assertThrows(IdentityException.class,task::run).status()).isEqualTo(code);}
    Receipt upload(UUID conversation,String key,String name,String mime,byte[] bytes){
        return service.upload(conversation,key,name,mime,()->new ByteArrayInputStream(bytes));
    }
    Attachment create(UUID conversation,String key){return JSON.readValue(upload(conversation,key,"foto teste.png","image/png",png).json(),Attachment.class);}
    void message(UUID id,UUID conversation,UUID channel,UUID episode,UUID actor){
        jdbc.update("insert into messages values (?,?,?,?,'OUTBOUND','HUMAN',?,'QUEUED')",id,conversation,channel,episode,actor);
    }
    void link(UUID conv,UUID a,UUID msg){
        new TransactionTemplate(tm).executeWithoutResult(t->service.linkToQueuedMessage(conv,a,msg,UUID.randomUUID()));
    }
    @Test void approvedInboxAttachmentRequiresAcceptedAssignmentAndCurrentSpecificChannel(){
        var own=create(C1,"approved-own");var privateFile=create(CP,"approved-private");
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){record(e);}public void deniedOrFailed(Event e){record(e);}};
        var storage=new PrivateStorage(){public void put(UUID i,byte[] b){throw new AssertionError();}public Optional<byte[]> get(UUID i,long max){reads.incrementAndGet();return jdbc.query("select bytes from attachment_test_storage where id=? and octet_length(bytes)<=?",(r,n)->r.getBytes(1),i,max).stream().findFirst();}};
        var grants=new java.util.concurrent.atomic.AtomicReference<Set<UUID>>(Set.of());
        var facade=com.atlantic.crm.conversation.AttendanceReadServices.approved(jdbc,p->grants.get(),sessions,audit,new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        int before=reads.get();
        jdbc.update("update conversations set state='WAITING' where id=?",C1);
        status(403,()->facade.download(C1,own.id()));assertThat(reads.get()).isEqualTo(before);
        jdbc.update("update conversations set state='IN_PROGRESS' where id=?",C1);
        assertThat(facade.download(C1,own.id()).bytes()).containsExactly(png);
        status(404,()->facade.download(CP,privateFile.id()));
        grants.set(Set.of(PERSONAL));assertThat(facade.download(CP,privateFile.id()).bytes()).containsExactly(png);
        grants.set(Set.of());status(404,()->facade.download(CP,privateFile.id()));
        jdbc.update("update conversations set assignee_id=? where id=?",AGENT2,C1);
        status(404,()->facade.download(C1,own.id()));
        assertThat(reads.get()).isEqualTo(before+2);
    }

    @Test void composedReadOnlyDownloadChecksAllScopesAndSharedAudit(){
        Attachment own=create(C1,"own-read");Attachment privateFile=create(CP,"personal-read");
        UUID msg=id(100);message(msg,C1,OFFICIAL,E1,OWNER);link(C1,own.id(),msg);
        Attachment unlinked=create(C1,"unlinked-read");
        jdbc.execute("create table audit_events(id uuid primary key,actor_user_id uuid,actor_type text not null,action text not null,target_type text not null,target_id uuid,outcome text not null,reason_code text,correlation_id uuid not null,created_at timestamptz not null,metadata jsonb not null)");
        var approval=new java.util.concurrent.atomic.AtomicReference<com.atlantic.crm.conversation.AttendanceReadAccess.Decision>();
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var storage=new PrivateStorage(){public void put(UUID i,byte[] bytes){throw new AssertionError("read only");}public Optional<byte[]> get(UUID i,long max){reads.incrementAndGet();return jdbc.query("select bytes from attachment_test_storage where id=? and octet_length(bytes)<=?",(r,n)->r.getBytes(1),i,max).stream().findFirst();}};
        var composed=new com.atlantic.crm.conversation.AttendanceReadServices(jdbc,p->Optional.ofNullable(approval.get()),sessions,new com.atlantic.crm.shared.JdbcIdentityAudit(jdbc,JSON),new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        Set<String> caps=Set.of("channel.read","channel.personal.access","conversation.read","message.read","attachment.read");
        int before=reads.get();status(404,()->composed.download(C1,own.id()));assertThat(reads.get()).isEqualTo(before);
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,caps,Set.of()));
        assertThat(composed.download(C1,own.id()).bytes()).containsExactly(png);
        assertThat(composed.download(C1,unlinked.id()).bytes()).containsExactly(png);
        status(404,()->composed.download(CP,privateFile.id()));status(404,()->composed.download(C1,privateFile.id()));
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,caps,Set.of(OWNER)));
        assertThat(composed.download(CP,privateFile.id()).bytes()).containsExactly(png);
        as(MANAGER);approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(MANAGER,0),A,ConversationPolicy.ReadScope.TEAM,caps,Set.of()));
        assertThat(composed.download(C1,own.id()).bytes()).containsExactly(png);
        status(404,()->composed.download(C1,unlinked.id()));status(404,()->composed.download(CP,privateFile.id()));
        as(OTHER);approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OTHER,0),B,ConversationPolicy.ReadScope.OWN,caps,Set.of()));
        status(404,()->composed.download(C1,own.id()));
        assertThat(reads.get()).isEqualTo(before+4);
        assertThat(jdbc.queryForObject("select count(*) from audit_events where target_type='ATTACHMENT' and actor_type='HUMAN' and outcome='SUCCESS'",Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from audit_events where outcome='DENIED' and target_id is not null",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_events where metadata<>'{}'::jsonb",Integer.class)).isZero();
    }
    @Test void uploadDownloadIdempotencyAndSafeMetadata(){
        Receipt first=upload(C1,"one","foto teste.png","image/png",png);
        assertThat(first.status()).isEqualTo(201);
        Attachment a=JSON.readValue(first.json(),Attachment.class);
        assertThat(a.state()).isEqualTo(State.READY);assertThat(a.fileName()).isEqualTo("foto_teste.png");
        assertThat(a.sha256()).isEqualTo(AttachmentValidation.sha(png));
        assertThat(service.download(C1,a.id()).bytes()).containsExactly(png);
        assertThat(upload(C1,"one","foto teste.png","image/png",png)).isEqualTo(first);
        assertThat(scans.get()).isEqualTo(1);assertThat(count("attachments")).isEqualTo(1);
        assertThat(count("attachment_test_storage")).isEqualTo(1);assertThat(count("attachment_test_receipts")).isEqualTo(1);
        status(409,()->upload(C1,"one","different.png","image/png",png));
    }
    @Test void unauthorizedUploadDoesNotReadBytes(){
        as(OTHER);status(404,()->service.upload(C1,"one","a.png","image/png",()->{throw new AssertionError("read unauthorized bytes");}));
        as(OWNER);approvedRules=false;status(403,()->service.upload(C1,"one","a.png","image/png",()->{throw new AssertionError("read without approved rules");}));
        assertThat(count("attachments")).isZero();assertThat(scans.get()).isZero();
    }
    @Test void invalidInputsNoPersistence(){
        status(413,()->upload(C1,"big","a.png","image/png",new byte[1025]));
        status(415,()->upload(C1,"bad","a.png","image/png",new byte[]{'M','Z'}));
        status(415,()->upload(C1,"mime","a.png","application/pdf",png));
        status(400,()->upload(C1,"path","../a.png","image/png",png));
        assertThat(count("attachments")).isZero();assertThat(count("attachment_test_receipts")).isZero();
    }
    @Test void quarantineAndUnavailableScannerFailClosed(){
        verdict=Verdict.MALICIOUS;Attachment a=create(C1,"malicious");
        assertThat(a.state()).isEqualTo(State.REJECTED);assertThat(count("attachment_test_storage")).isZero();
        status(409,()->service.download(C1,a.id()));assertThat(reads.get()).isZero();
        assertThat(create(C1,"malicious")).isEqualTo(a);assertThat(scans.get()).isEqualTo(1);
        verdict=Verdict.UNAVAILABLE;status(503,()->create(C1,"unavailable"));
        assertThat(count("attachments")).isEqualTo(1);assertThat(count("attachment_test_receipts")).isEqualTo(1);
    }
    @Test void fixtureF06ForeignAttachmentReturnsNoBytes(){
        JsonNode fixture=null;for(JsonNode n:fixtures.get("cases"))if("F06".equals(n.get("id").asText()))fixture=n;
        assertThat(fixture).isNotNull();
        Attachment a=create(C1,"one");as(OTHER);
        status(404,()->service.download(C1,a.id()));status(404,()->service.download(C2,a.id()));
        assertThat(reads.get()).isZero();as(null);status(401,()->service.download(C1,a.id()));
        as(OWNER);assertThat(service.download(C1,a.id()).bytes()).containsExactly(png);
    }
    @Test void sameTeamDraftAndPersonalIsolation(){
        Attachment draft=create(C1,"draft"),personalFile=create(CP,"personal");
        as(AGENT2);status(404,()->service.download(C1,draft.id()));status(404,()->service.download(CP,personalFile.id()));
        as(MANAGER);status(404,()->service.download(CP,personalFile.id()));
        as(OWNER);personal=false;status(404,()->service.download(CP,personalFile.id()));assertThat(reads.get()).isZero();
    }
    @Test void linkedOnlyToMatchingQueuedMessageAndCannotRelink(){
        Attachment a=create(C1,"one");UUID m=id(101),m2=id(102),foreign=id(103);
        message(m,C1,OFFICIAL,E1,OWNER);message(m2,C1,OFFICIAL,E1,OWNER);message(foreign,C2,INSTAGRAM,E2,OTHER);
        status(404,()->link(C1,a.id(),foreign));status(404,()->link(C1,a.id(),id(999)));
        link(C1,a.id(),m);link(C1,a.id(),m);status(409,()->link(C1,a.id(),m2));
        assertThat(jdbc.queryForObject("select message_id from attachments where id=?",UUID.class,a.id())).isEqualTo(m);
        assertThat(jdbc.queryForObject("select count(*) from attachment_test_audit where action='ATTACHMENT_LINKED'",Integer.class)).isEqualTo(1);
        as(AGENT2);assertThat(service.download(C1,a.id()).bytes()).containsExactly(png);
    }
    @Test void lossOfAssignmentAndPermissionRecheckedOnReplay(){
        Attachment a=create(C1,"one");
        jdbc.update("update conversations set assignee_id=? where id=?",AGENT2,C1);
        status(403,()->create(C1,"one"));assertThat(count("attachments")).isEqualTo(1);
        jdbc.update("update conversations set assignee_id=? where id=?",OWNER,C1);
        jdbc.update("update users set authz_version=1 where id=?",OWNER);
        status(401,()->service.download(C1,a.id()));status(401,()->create(C1,"one"));
    }
    @Test void storageTamperingAndAuditFailureDoNotReturnBytes(){
        Attachment a=create(C1,"one");jdbc.update("update attachment_test_storage set bytes=? where id=?",new byte[]{1},a.id());
        status(503,()->service.download(C1,a.id()));
        failAudit=true;status(503,()->create(C1,"rollback"));
        assertThat(count("attachments")).isEqualTo(1);assertThat(count("attachment_test_storage")).isEqualTo(1);
        assertThat(count("attachment_test_receipts")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from attachment_test_audit where outcome='FAILURE' and target is null",Integer.class)).isEqualTo(2);
    }
    @Test void concurrentReplaySingleEffect()throws Exception{
        ExecutorService pool=Executors.newFixedThreadPool(2);CyclicBarrier gate=new CyclicBarrier(2);
        try{
            List<Future<Receipt>> results=new ArrayList<>();
            for(int i=0;i<2;i++)results.add(pool.submit(()->{as(OWNER);try{gate.await(10,TimeUnit.SECONDS);return upload(C1,"same","a.png","image/png",png);}finally{principal.remove();}}));
            assertThat(results.get(0).get(40,TimeUnit.SECONDS)).isEqualTo(results.get(1).get(40,TimeUnit.SECONDS));
        }finally{pool.shutdown();assertThat(pool.awaitTermination(40,TimeUnit.SECONDS)).isTrue();}
        assertThat(count("attachments")).isEqualTo(1);assertThat(count("attachment_test_storage")).isEqualTo(1);
        assertThat(count("attachment_test_receipts")).isEqualTo(1);assertThat(scans.get()).isEqualTo(1);
    }
    @Test void mvcMultipartAndPrivateDownloadHeaders()throws Exception{
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new AttachmentController(service)).build();
        var file=new org.springframework.mock.web.MockMultipartFile("file","fixture.png","image/png",png);
        String result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/conversations/"+C1+"/attachments")
            .file(file).header("Idempotency-Key","mvc"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
            .andReturn().getResponse().getContentAsString();
        Attachment a=JSON.readValue(result,Attachment.class);
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/conversations/"+C1+"/attachments/"+a.id());
        var response=mvc.perform(request)
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Content-Type-Options","nosniff"))
            .andReturn().getResponse();
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment");
        assertThat(response.getContentAsByteArray()).containsExactly(png);
        as(OTHER);var denied=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/conversations/"+C1+"/attachments/"+a.id()))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound()).andReturn().getResponse();
        assertThat(denied.getContentType()).contains("application/problem+json");
        assertThat(denied.getContentAsByteArray()).isNotEqualTo(png);
    }
    @Test void attachmentCapabilitiesAndPendingStateAreIndependent(){
        Attachment a=create(C1,"one");
        jdbc.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='attachment.read')",Timestamp.from(CLOCK.instant()),SELLER_ROLE);
        status(403,()->service.download(C1,a.id()));assertThat(reads.get()).isZero();
        jdbc.update("update role_permissions set revoked_at=null where role_id=? and permission_id=(select id from permissions where code='attachment.read')",SELLER_ROLE);
        jdbc.update("update attachments set state='PENDING' where id=?",a.id());
        status(409,()->service.download(C1,a.id()));assertThat(reads.get()).isZero();
        jdbc.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='attachment.create')",Timestamp.from(CLOCK.instant()),SELLER_ROLE);
        status(403,()->create(C1,"other"));assertThat(count("attachments")).isEqualTo(1);
    }
    @Test void linkRequiresCurrentEpisodeAndRollsBackOnAuditFailure(){
        Attachment a=create(C1,"one");UUID old=id(101),valid=id(102);
        message(old,C1,OFFICIAL,id(999),OWNER);message(valid,C1,OFFICIAL,E1,OWNER);
        status(404,()->link(C1,a.id(),old));
        failAudit=true;assertThrows(IllegalStateException.class,()->link(C1,a.id(),valid));
        assertThat(jdbc.queryForObject("select message_id from attachments where id=?",UUID.class,a.id())).isNull();
        failAudit=false;link(C1,a.id(),valid);
        assertThat(jdbc.queryForObject("select message_id from attachments where id=?",UUID.class,a.id())).isEqualTo(valid);
    }
    @Test void storageBoundAndAbsenceFailClosed(){
        Attachment a=create(C1,"one");
        jdbc.update("update attachment_test_storage set bytes=? where id=?",Arrays.copyOf(png,png.length+1),a.id());
        status(503,()->service.download(C1,a.id()));
        jdbc.update("delete from attachment_test_storage where id=?",a.id());
        status(503,()->service.download(C1,a.id()));
        assertThat(count("attachments")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from attachment_test_audit where outcome='FAILURE' and target is null",Integer.class)).isEqualTo(2);
    }
}

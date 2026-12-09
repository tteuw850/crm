package com.atlantic.crm.conversation;
import com.atlantic.crm.channel.*;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.atlantic.crm.conversation.ConversationModel.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class ConversationPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("conversation_a204_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Instant NOW=Instant.parse("2026-01-15T12:00:00Z");
    static final Clock CLOCK=Clock.fixed(NOW,ZoneOffset.UTC);
    static UUID id(int n){return UUID.fromString(String.format("00000000-0000-4000-8000-%012d",n));}
    static final UUID A=id(1),B=id(2),OWNER=id(11),AGENT2=id(12),AGENT3=id(13),OTHER=id(14),MANAGER=id(15);
    static final UUID OFFICIAL=id(21),PERSONAL=id(22),INSTAGRAM=id(23),I1=id(31),IP=id(32),I2=id(33),CONV=id(41);
    static final UUID MASTER_ROLE=id(81),SELLER_ROLE=id(82),MANAGER_ROLE=id(83);
    static final List<String> CAPS=List.of("channel.read","channel.personal.access","conversation.read","conversation.create",
        "conversation.claim","conversation.transfer","conversation.close","conversation.reopen");
    static JsonNode fixtures;
    JdbcTemplate jdbc;DataSourceTransactionManager tm;ConversationRepository repo;ConversationService service;
    final ThreadLocal<Principal> principal=new ThreadLocal<>();
    volatile boolean personal=true,approve=true,failAudit=false;
    volatile ConversationPolicy.ReadScope read=ConversationPolicy.ReadScope.TEAM;
    @BeforeAll static void loadFixture()throws Exception{
        fixtures=JSON.readTree(Files.readString(Path.of("..","docs","qa","ATTENDANCE-FIXTURES.json")));
        assertThat(fixtures.get("fixtureVersion").asInt()).isEqualTo(1);
        assertThat(fixtures.get("synthetic").asBoolean()).isTrue();
        assertThat(fixtures.get("clock").get("epoch").asText()).isEqualTo(NOW.toString());
    }
    @BeforeEach void reset(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/conversation_a204_test"))
            throw new IllegalStateException("Disposable PostgreSQL required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        jdbc=new JdbcTemplate(ds);tm=new DataSourceTransactionManager(ds);repo=new ConversationRepository(jdbc);
        ConversationTestSchema.create(jdbc);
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
            jdbc.update("insert into channels values (?,?,?,?)",ch,n.get("kind").asText(),n.get("mode").asText(),
                n.has("ownerRef")?refs.get(n.get("ownerRef").asText()):null);
            jdbc.update("insert into channel_teams values (?,?)",ch,refs.get(n.get("teamRef").asText()));
        }
        for(JsonNode n:fixtures.get("seed").get("identities"))
            jdbc.update("insert into channel_identities values (?,?,null,?)",UUID.fromString(n.get("id").asText()),
                refs.get(n.get("channelRef").asText()),n.get("externalIdentityRef").asText());
        as(OWNER);
        ChannelAccess access=new JdbcChannelAccess(jdbc,(p,caps,teams)->{
            Set<UUID> owners=personal&&(p.userId().equals(OWNER)||p.userId().equals(MANAGER))?Set.of(OWNER):Set.of();
            return new ChannelAccess.Scope(caps,teams,owners,p.userId().equals(OWNER)?owners:Set.of());
        });
        ConversationPolicy policy=new ConversationPolicy(){
            public ReadScope readScope(Principal p,ChannelAccess.Scope scope){return approve?read:ReadScope.NONE;}
            public boolean approved(Principal p,String capability,Conversation c){return approve;}
            public boolean personalAction(Principal p,Action a,ChannelRef ch){return p.userId().equals(ch.owner());}
            public boolean eligible(Principal p,UUID candidate,UUID team,ChannelRef ch){return approve;}
            public boolean contactVisible(Principal p,UUID contact,UUID team){return approve&&team.equals(A);}
        };
        Sessions sessions=new Sessions(){
            public Principal current(){return principal.get();}
            public void revokeAll(UUID user,String reason,Instant now){throw new UnsupportedOperationException();}
        };
        Audit audit=new Audit(){
            public void success(Event e){if(failAudit)throw new IllegalStateException("fixture rollback");writeAudit(e);}
            public void deniedOrFailed(Event e){assertThat(e.targetId()).isNull();assertThat(e.protectedMetadata()).isEmpty();writeAudit(e);}
        };
        service=new ConversationService(repo,access,policy,sessions,this::receipt,audit,new IdentityCursor(new byte[32]),CLOCK,JSON,tm);
    }
    @AfterEach void clear(){principal.remove();}
    void as(UUID actor){if(actor==null)principal.remove();else principal.set(new Principal(actor,0));}
    void writeAudit(Event e){jdbc.update("insert into conversation_test_audit values (?,?,?,?,?,?,?)",
        e.actorId(),e.action(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId(),JSON.writeValueAsString(e.protectedMetadata()));}
    Receipt receipt(Key k,String hash,Instant now,Supplier<Receipt> work){
        Object[] args={k.principalId(),k.method(),k.route(),k.key()};
        var old=jdbc.query("select hash,status,body from conversation_test_receipts where principal_id=? and method=? and route=? and idem_key=?",
            (r,n)->Map.entry(r.getString(1),new Receipt(r.getInt(2),r.getString(3))),args);
        if(!old.isEmpty()){
            var v=old.getFirst();if(!v.getKey().equals(hash))throw new IdentityException(409,"IDEMPOTENCY_CONFLICT");return v.getValue();
        }
        Receipt r=work.get();jdbc.update("insert into conversation_test_receipts values (?,?,?,?,?,?,?)",
            k.principalId(),k.method(),k.route(),k.key(),hash,r.status(),r.json());return r;
    }
    ConversationService.Mutation mutation(Receipt r){return JSON.readValue(r.json(),ConversationService.Mutation.class);}
    ConversationService.Mutation create(UUID channel,UUID identity,String key){return mutation(service.create(new Create(channel,identity,null),key));}
    Conversation seed(State state,UUID assignee,long version){
        Conversation v=new Conversation(CONV,OFFICIAL,I1,null,null,A,assignee,state,version,id(90),NOW,NOW,NOW,null,null,state==State.CLOSED?NOW:null);
        new TransactionTemplate(tm).executeWithoutResult(tx->{
            repo.insert(v);if(state==State.CLOSED)jdbc.update("update conversation_episodes set closed_at=? where id=?",java.sql.Timestamp.from(NOW),v.episodeId());
        });return v;
    }
    void status(int expected,Runnable action){assertThat(assertThrows(IdentityException.class,action::run).status()).isEqualTo(expected);}
    int count(String table){return jdbc.queryForObject("select count(*) from "+table,Integer.class);}
    Filter filter(int limit,String cursor){return new Filter(null,null,null,null,null,null,limit,cursor);}
    Change claim(long v){return new Change(v,null,null,null);}
    Change reason(long v){return new Change(v,null,null,"fixture: reason");}
    Change transfer(long v,UUID team,UUID target){return new Change(v,team,target,"fixture: transfer");}
    @Test void approvedPolicyGlobalCorporatePersonalByChannelAndQueueMetadata(){
        jdbc.execute("alter table users add column name text; alter table teams add column name text; alter table customers add column name text; alter table customers add column city text; alter table customers add column uf text");
        UUID master=id(75),extraPersonal=id(76),extraIdentity=id(77),extraConversation=id(78);
        jdbc.update("insert into users(id,status,authz_version,password_hash) values (?,'ACTIVE',0,?)",master,"$argon2id$fixture-only");
        jdbc.update("insert into user_roles values (?,?,null)",master,MASTER_ROLE);
        for(String cap:CAPS)jdbc.update("insert into role_permissions select ?,id,null from permissions where code=?",MASTER_ROLE,cap);
        jdbc.execute("alter table customers add column owner_user_id uuid references users");
        UUID contact=id(70),customerPermission=id(71);
        jdbc.update("insert into permissions values (?,?)",customerPermission,"customer.read");
        for(UUID role:List.of(MASTER_ROLE,SELLER_ROLE,MANAGER_ROLE))jdbc.update("insert into role_permissions values (?,?,null)",role,customerPermission);
        jdbc.update("insert into customers(id,team_id,active,owner_user_id) values (?,?,true,?)",contact,A,OWNER);
        jdbc.update("update customers set name='Synthetic customer',city='Fixture city',uf='MG' where id=?",contact);
        jdbc.update("update users set name='Synthetic seller' where id=?",OWNER);
        jdbc.update("update teams set name='Synthetic team' where id=?",A);
        jdbc.update("update channel_identities set contact_id=? where id=?",contact,I1);
        jdbc.update("insert into channels values (?,'WHATSAPP_PERSONAL','FAKE',?)",extraPersonal,OWNER);
        jdbc.update("insert into channel_teams values (?,?)",extraPersonal,A);
        jdbc.update("insert into channel_identities values (?,?,null,?)",extraIdentity,extraPersonal,"synthetic-private-two");
        var queue=new Conversation(CONV,OFFICIAL,I1,contact,id(72),A,OWNER,State.WAITING,0,id(90),NOW,NOW,NOW,NOW,null,null);
        var personalConversation=new Conversation(id(43),PERSONAL,IP,null,null,A,OWNER,State.IN_PROGRESS,0,id(92),NOW,NOW,NOW,null,null,null);
        var foreign=new Conversation(id(44),INSTAGRAM,I2,null,null,B,OTHER,State.IN_PROGRESS,0,id(93),NOW,NOW,NOW,null,null,null);
        var secondPersonal=new Conversation(extraConversation,extraPersonal,extraIdentity,null,null,A,OWNER,State.IN_PROGRESS,0,id(94),NOW,NOW,NOW,null,null,null);
        new TransactionTemplate(tm).executeWithoutResult(t->{repo.insert(queue);repo.insert(personalConversation);repo.insert(foreign);repo.insert(secondPersonal);});
        var grants=new java.util.concurrent.atomic.AtomicReference<Set<UUID>>(Set.of());
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){writeAudit(e);}public void deniedOrFailed(Event e){writeAudit(e);}};
        var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){public void put(UUID i,byte[] b){throw new AssertionError();}public Optional<byte[]> get(UUID i,long max){throw new AssertionError();}};
        var composed=AttendanceReadServices.approved(jdbc,p->grants.get(),sessions,audit,new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        var access=AttendanceReadAccess.approved(jdbc,p->grants.get());
        as(master);
        assertThat(composed.list(filter(50,null)).items()).extracting(v->v.conversation().id()).containsExactlyInAnyOrder(CONV,foreign.id());
        assertThat(composed.detail(CONV).conversation().contactId()).isEqualTo(contact);
        assertThat(composed.customer(CONV).orElseThrow().name()).isEqualTo("Synthetic customer");
        status(404,()->composed.detail(personalConversation.id()));
        grants.set(Set.of(PERSONAL));
        assertThat(composed.detail(personalConversation.id()).conversation().id()).isEqualTo(personalConversation.id());
        status(404,()->composed.detail(secondPersonal.id()));
        assertThat(new TransactionTemplate(tm).<Boolean>execute(t->access.eligible(principal.get(),master,A,new ChannelRef(OFFICIAL,"WHATSAPP_OFFICIAL","FAKE",null,List.of(A))))).isFalse();
        grants.set(Set.of());as(OWNER);
        var redacted=composed.detail(CONV).conversation();
        assertThat(redacted.channelIdentityId()).isNull();assertThat(redacted.contactId()).isNull();assertThat(redacted.leadId()).isNull();
        status(403,()->composed.customer(CONV));
        jdbc.update("update conversations set state='CLOSED',closed_at=?,version=1 where id=?",java.sql.Timestamp.from(NOW),CONV);
        assertThat(composed.detail(CONV).conversation().contactId()).isNull();
        status(403,()->composed.customer(CONV));
        jdbc.update("update conversations set state='WAITING',closed_at=null,version=0 where id=?",CONV);
        assertThat(composed.detail(CONV).allowedActions()).isEmpty();
        status(404,()->composed.detail(foreign.id()));
        jdbc.update("update conversations set state='IN_PROGRESS' where id=?",CONV);
        assertThat(composed.detail(CONV).conversation().contactId()).isEqualTo(contact);
        var summary=composed.customer(CONV).orElseThrow();
        assertThat(summary.name()).isEqualTo("Synthetic customer");
        assertThat(summary.portfolioOwner()).isEqualTo("Synthetic seller");
        assertThat(summary.teamLabel()).isEqualTo("Synthetic team");
        new TransactionTemplate(tm).executeWithoutResult(t->{
            var old=repo.get(CONV,true).orElseThrow();
            var closed=ConversationTransitions.apply(old,Action.CLOSE,OWNER,new Change(0,null,null,"fixture"),NOW);
            repo.update(old,closed);repo.event(old,closed,"conversation.closed",OWNER,UUID.randomUUID());
        });
        assertThat(composed.customer(CONV).orElseThrow().name()).isEqualTo("Synthetic customer");
        jdbc.update("update customers set owner_user_id=? where id=?",AGENT2,contact);
        status(404,()->composed.detail(CONV));status(404,()->composed.customer(CONV));
        as(MANAGER);
        assertThat(composed.detail(CONV).conversation().contactId()).isEqualTo(contact);
        assertThat(new TransactionTemplate(tm).<Boolean>execute(t->access.eligible(principal.get(),MANAGER,A,new ChannelRef(OFFICIAL,"WHATSAPP_OFFICIAL","FAKE",null,List.of(A))))).isTrue();
        status(404,()->composed.detail(foreign.id()));
        jdbc.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='conversation.read')",java.sql.Timestamp.from(NOW),MANAGER_ROLE);
        status(403,()->composed.list(filter(50,null)));
    }

    @Test void explicitReadServicesListAndDetailRespectPortfolioPersonalAndTeam(){
        jdbc.execute("alter table customers add column owner_user_id uuid references users");
        UUID contact=id(70);
        jdbc.update("insert into customers(id,team_id,active,owner_user_id) values (?,?,true,?)",contact,A,AGENT2);
        jdbc.update("insert into channel_identities values (?,?,?,?)",id(34),OFFICIAL,contact,"synthetic-other-portfolio");
        var own=seed(State.IN_PROGRESS,OWNER,0);
        var otherPortfolio=new Conversation(id(42),OFFICIAL,id(34),contact,null,A,AGENT2,State.IN_PROGRESS,0,id(91),NOW,NOW,NOW,null,null,null);
        var personalConversation=new Conversation(id(43),PERSONAL,IP,null,null,A,OWNER,State.IN_PROGRESS,0,id(92),NOW,NOW,NOW,null,null,null);
        var foreign=new Conversation(id(44),INSTAGRAM,I2,null,null,B,OTHER,State.IN_PROGRESS,0,id(93),NOW,NOW,NOW,null,null,null);
        new TransactionTemplate(tm).executeWithoutResult(t->{repo.insert(otherPortfolio);repo.insert(personalConversation);repo.insert(foreign);});
        UUID customerPermission=UUID.randomUUID();
        jdbc.update("insert into permissions values (?,?)",customerPermission,"customer.read");
        jdbc.update("insert into role_permissions values (?,?,null),(?,?,null)",SELLER_ROLE,customerPermission,MANAGER_ROLE,customerPermission);
        var approval=new java.util.concurrent.atomic.AtomicReference<AttendanceReadAccess.Decision>();
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){writeAudit(e);}public void deniedOrFailed(Event e){writeAudit(e);}};
        var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){public void put(UUID i,byte[] b){throw new AssertionError("read only");}public Optional<byte[]> get(UUID i,long max){return Optional.empty();}};
        var composed=new AttendanceReadServices(jdbc,p->Optional.ofNullable(approval.get()),sessions,audit,new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        Set<String> caps=Set.of("channel.read","channel.personal.access","conversation.read");
        status(403,()->composed.list(filter(50,null)));
        approval.set(new AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,caps,Set.of()));
        assertThat(composed.list(filter(50,null)).items()).extracting(v->v.conversation().id()).containsExactly(own.id());
        assertThat(composed.detail(own.id()).allowedActions()).isEmpty();
        status(404,()->composed.detail(otherPortfolio.id()));status(404,()->composed.detail(personalConversation.id()));status(404,()->composed.detail(foreign.id()));
        approval.set(new AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,caps,Set.of(OWNER)));
        var first=composed.list(filter(1,null));assertThat(first.nextCursor()).isNotNull();
        assertThat(composed.list(filter(1,first.nextCursor())).items()).hasSize(1);
        assertThat(composed.detail(personalConversation.id()).conversation().id()).isEqualTo(personalConversation.id());
        approval.set(new AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,caps,Set.of()));
        status(400,()->composed.list(filter(1,first.nextCursor())));
        as(MANAGER);approval.set(new AttendanceReadAccess.Decision(new Principal(MANAGER,0),A,ConversationPolicy.ReadScope.TEAM,caps,Set.of()));
        assertThat(composed.list(filter(50,null)).items()).extracting(v->v.conversation().id()).containsExactlyInAnyOrder(own.id(),otherPortfolio.id());
        status(404,()->composed.detail(personalConversation.id()));status(404,()->composed.detail(foreign.id()));
        as(AGENT2);approval.set(new AttendanceReadAccess.Decision(new Principal(AGENT2,0),A,ConversationPolicy.ReadScope.OWN,caps,Set.of(OWNER)));
        assertThat(composed.list(filter(50,null)).items()).extracting(v->v.conversation().id()).containsExactly(otherPortfolio.id());
        jdbc.update("update customers set owner_user_id=? where id=?",OWNER,contact);
        assertThat(composed.list(filter(50,null)).items()).isEmpty();status(404,()->composed.detail(otherPortfolio.id()));
        assertThat(count("conversation_events")).isEqualTo(0);
    }
    @Test void creationReplayAndActiveConstraint(){
        var in=new Create(OFFICIAL,I1,null);
        Receipt first=service.create(in,"create");var v=mutation(first);
        assertThat(first.status()).isEqualTo(201);assertThat(v.state()).isEqualTo(State.WAITING);assertThat(v.assigneeId()).isNull();
        assertThat(service.create(in,"create")).isEqualTo(first);
        status(409,()->service.create(in,"new-key"));
        status(409,()->service.create(new Create(PERSONAL,IP,null),"create"));
        assertThat(count("conversations")).isEqualTo(1);assertThat(count("conversation_episodes")).isEqualTo(1);
        assertThat(count("conversation_events")).isEqualTo(1);assertThat(count("conversation_test_receipts")).isEqualTo(1);
    }
    @Test void identityMustBelongToChannelAndContactMustBeBound(){
        status(404,()->service.create(new Create(OFFICIAL,IP,null),"wrong-id"));
        status(404,()->service.create(new Create(OFFICIAL,I1,id(70)),"unbound"));
        UUID contact=id(70);jdbc.update("insert into customers values (?,?,true)",contact,A);
        jdbc.update("update channel_identities set contact_id=? where id=?",contact,I1);
        var v=create(OFFICIAL,I1,"bound");
        assertThat(service.get(v.id()).conversation().contactId()).isEqualTo(contact);
    }
    @Test void fixtureF07ConcurrentClaimOneWinner()throws Exception{
        JsonNode f=null;for(JsonNode n:fixtures.get("cases"))if("F07".equals(n.get("id").asText()))f=n;
        assertThat(f).isNotNull();long version=f.get("initial").get("version").asLong();
        seed(State.WAITING,null,version);
        ExecutorService pool=Executors.newFixedThreadPool(2);CyclicBarrier gate=new CyclicBarrier(2);
        try{
            List<Future<Integer>> results=new ArrayList<>();
            for(UUID actor:List.of(OWNER,AGENT2))results.add(pool.submit(()->{
                as(actor);
                try{gate.await(10,TimeUnit.SECONDS);return service.change(CONV,Action.CLAIM,claim(version),"claim-"+actor).status();}
                catch(IdentityException e){return e.status();}finally{principal.remove();}
            }));
            assertThat(List.of(results.get(0).get(30,TimeUnit.SECONDS),results.get(1).get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }finally{pool.shutdown();assertThat(pool.awaitTermination(30,TimeUnit.SECONDS)).isTrue();}
        var v=service.get(CONV).conversation();
        assertThat(v.state()).isEqualTo(State.IN_PROGRESS);assertThat(v.version()).isEqualTo(version+1);
        assertThat(v.assigneeId()).isIn(OWNER,AGENT2);assertThat(count("conversation_events")).isEqualTo(1);
        assertThat(count("conversation_test_receipts")).isEqualTo(1);
    }
    @Test void fixtureF13TransferCloseAndManualReopen(){
        seed(State.IN_PROGRESS,OWNER,2);
        var transferred=mutation(service.change(CONV,Action.TRANSFER,transfer(2,A,AGENT2),"transfer"));
        assertThat(transferred.state()).isEqualTo(State.WAITING);assertThat(transferred.assigneeId()).isEqualTo(AGENT2);
        status(409,()->service.change(CONV,Action.CLAIM,claim(3),"steal"));
        as(AGENT2);var claimed=mutation(service.change(CONV,Action.CLAIM,claim(3),"claim"));
        assertThat(claimed.state()).isEqualTo(State.IN_PROGRESS);
        var closed=mutation(service.change(CONV,Action.CLOSE,reason(4),"close"));
        assertThat(closed.state()).isEqualTo(State.CLOSED);assertThat(count("conversation_episodes")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select closed_at is not null from conversation_episodes where id=?",Boolean.class,closed.episodeId())).isTrue();
        var reopened=mutation(service.change(CONV,Action.REOPEN,reason(5),"reopen"));
        assertThat(reopened.state()).isEqualTo(State.WAITING);assertThat(reopened.assigneeId()).isNull();
        assertThat(reopened.episodeId()).isNotEqualTo(closed.episodeId());
        assertThat(count("conversation_episodes")).isEqualTo(2);assertThat(count("conversation_events")).isEqualTo(4);
        assertThat(service.get(CONV).conversation().waitingSince()).isNull();
    }
    @Test void stateAndVersionConflicts(){
        seed(State.WAITING,null,2);
        status(409,()->service.change(CONV,Action.TRANSFER,transfer(2,A,AGENT2),"invalid"));
        status(409,()->service.change(CONV,Action.REOPEN,reason(2),"invalid-reopen"));
        status(409,()->service.change(CONV,Action.CLAIM,claim(1),"stale"));
        Receipt r=service.change(CONV,Action.CLAIM,claim(2),"claim");
        assertThat(service.change(CONV,Action.CLAIM,claim(2),"claim")).isEqualTo(r);
        status(409,()->service.change(CONV,Action.CLAIM,claim(3),"claim"));
        status(409,()->service.change(CONV,Action.CLAIM,claim(3),"again"));
        assertThat(count("conversation_events")).isEqualTo(1);
    }
    @Test void reopenCannotDuplicateAnActiveIdentity(){
        seed(State.CLOSED,OWNER,2);create(OFFICIAL,I1,"new");
        status(409,()->service.change(CONV,Action.REOPEN,reason(2),"reopen"));
        assertThat(service.get(CONV).conversation().state()).isEqualTo(State.CLOSED);
        assertThat(count("conversation_episodes")).isEqualTo(2);
    }
    @Test void targetMustBeEligibleAndWithinChannel(){
        seed(State.IN_PROGRESS,OWNER,2);
        status(404,()->service.change(CONV,Action.TRANSFER,transfer(2,B,OTHER),"foreign-team"));
        status(404,()->service.change(CONV,Action.TRANSFER,transfer(2,A,OTHER),"foreign-user"));
        status(404,()->service.change(CONV,Action.TRANSFER,transfer(2,A,MANAGER),"non-seller"));
        jdbc.update("update seller_profiles set active=false where user_id=?",AGENT2);
        status(404,()->service.change(CONV,Action.TRANSFER,transfer(2,A,AGENT2),"inactive"));
        assertThat(service.get(CONV).conversation().version()).isEqualTo(2);
        assertThat(count("conversation_events")).isZero();
    }
    @Test void isolationByChannelTeamOwnerAndPolicy(){
        var one=create(OFFICIAL,I1,"official");var own=create(PERSONAL,IP,"personal");
        as(OTHER);var other=create(INSTAGRAM,I2,"instagram");
        assertThat(service.list(filter(50,null)).items()).extracting(v->v.conversation().id()).containsExactly(other.id());
        status(404,()->service.get(one.id()));status(404,()->service.get(own.id()));
        as(AGENT2);assertThat(service.list(filter(50,null)).items()).extracting(v->v.conversation().id()).containsExactly(one.id());
        status(404,()->service.get(own.id()));
        as(MANAGER);assertThat(service.get(own.id()).allowedActions()).isEmpty();
        status(403,()->service.change(own.id(),Action.CLOSE,reason(0),"personal-close"));
        as(OWNER);personal=false;status(404,()->service.get(own.id()));
        approve=false;status(403,()->service.list(filter(50,null)));status(404,()->service.get(one.id()));
        as(null);status(401,()->service.get(one.id()));
    }
    @Test void personalChannelCannotTransferToOtherSeller(){
        var personalConv=create(PERSONAL,IP,"personal");
        service.change(personalConv.id(),Action.CLAIM,claim(0),"claim");
        status(404,()->service.change(personalConv.id(),Action.TRANSFER,transfer(1,A,AGENT2),"transfer"));
        assertThat(service.get(personalConv.id()).conversation().assigneeId()).isEqualTo(OWNER);
    }
    @Test void auditRollbackAndIndependentFailure(){
        failAudit=true;
        status(503,()->create(OFFICIAL,I1,"rollback"));
        assertThat(count("conversations")).isZero();assertThat(count("conversation_episodes")).isZero();
        assertThat(count("conversation_events")).isZero();assertThat(count("conversation_test_receipts")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from conversation_test_audit where outcome='FAILURE' and target is null",Integer.class)).isEqualTo(1);
        failAudit=false;var created=create(OFFICIAL,I1,"rollback");
        failAudit=true;status(503,()->service.change(created.id(),Action.CLAIM,claim(0),"rollback-claim"));
        assertThat(service.get(created.id()).conversation().version()).isZero();
        assertThat(count("conversation_events")).isEqualTo(1);
    }
    @Test void replayAfterLostAccessOrAssignmentDenied(){
        seed(State.IN_PROGRESS,OWNER,2);read=ConversationPolicy.ReadScope.OWN;
        service.change(CONV,Action.TRANSFER,transfer(2,A,AGENT2),"transfer");
        status(404,()->service.change(CONV,Action.TRANSFER,transfer(2,A,AGENT2),"transfer"));
        as(AGENT2);var r=service.change(CONV,Action.CLAIM,claim(3),"claim");
        assertThat(service.change(CONV,Action.CLAIM,claim(3),"claim")).isEqualTo(r);
        jdbc.update("update users set authz_version=1 where id=?",AGENT2);
        status(401,()->service.change(CONV,Action.CLAIM,claim(3),"claim"));
    }
    @Test void scopedPaginationAndFilters(){
        var official=create(OFFICIAL,I1,"official");var personalConv=create(PERSONAL,IP,"personal");
        service.change(official.id(),Action.CLAIM,claim(0),"claim");
        Page first=service.list(filter(1,null));assertThat(first.items()).hasSize(1);assertThat(first.nextCursor()).isNotNull();
        Page next=service.list(filter(1,first.nextCursor()));assertThat(next.items()).hasSize(1);assertThat(next.nextCursor()).isNull();
        assertThat(List.of(first.items().getFirst().conversation().id(),next.items().getFirst().conversation().id())).containsExactlyInAnyOrder(official.id(),personalConv.id());
        assertThat(service.list(new Filter(State.IN_PROGRESS,OFFICIAL,A,OWNER,null,null,50,null)).items()).hasSize(1);
        as(AGENT2);status(400,()->service.list(filter(1,first.nextCursor())));
        as(OWNER);status(400,()->service.list(filter(2,first.nextCursor())));
        status(409,()->service.list(new Filter(null,null,null,null,null,"fixture",50,null)));
    }
    @Test void mvcRejectsInjectedActorAndState()throws Exception{
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new ConversationController(service)).build();
        var post=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/conversations");
        String bad=JSON.writeValueAsString(Map.of("channelId",OFFICIAL,"channelIdentityId",I1,"state","CLOSED"));
        mvc.perform(post.header("Idempotency-Key","bad").contentType("application/json").content(bad))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        String valid=JSON.writeValueAsString(Map.of("channelId",OFFICIAL,"channelIdentityId",I1));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/conversations")
                .header("Idempotency-Key","good").contentType("application/json").content(valid))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
        assertThat(count("conversations")).isEqualTo(1);
    }
}

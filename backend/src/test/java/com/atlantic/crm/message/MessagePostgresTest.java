package com.atlantic.crm.message;
import com.atlantic.crm.channel.*;
import com.atlantic.crm.channel.CommunicationAdapter.*;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import com.atlantic.crm.conversation.ConversationModel.ChannelRef;
import com.atlantic.crm.conversation.ConversationModel.Action;
import com.atlantic.crm.conversation.ConversationPolicy;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.nio.file.*;
import java.time.*;
import java.sql.Timestamp;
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
import static com.atlantic.crm.message.MessageModel.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class MessagePostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("message_a205_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Instant NOW=Instant.parse("2026-01-15T12:00:00Z");
    static final Clock CLOCK=Clock.fixed(NOW,ZoneOffset.UTC);
    static final AtomicInteger SCHEMA=new AtomicInteger();
    static UUID id(int n){return UUID.fromString(String.format("00000000-0000-4000-8000-%012d",n));}
    static final UUID A=id(1),B=id(2),OWNER=id(11),AGENT2=id(12),OTHER=id(14),MANAGER=id(15);
    static final UUID OFFICIAL=id(21),PERSONAL=id(22),INSTAGRAM=id(23),I1=id(31),IP=id(32),I2=id(33),C1=id(41),CP=id(43),C2=id(42),E1=id(91),EP=id(92),E2=id(93);
    static final UUID MASTER_ROLE=id(81),SELLER_ROLE=id(82),MANAGER_ROLE=id(83);
    static final List<String> CAPS=List.of("channel.read","channel.personal.access","conversation.read","message.read");
    static JsonNode fixtures;
    JdbcTemplate jdbc;DataSourceTransactionManager tm;MessageRepository repo;MessageStore store;MessageHistoryService history;
    ThreadLocal<Principal> principal=new ThreadLocal<>();
    volatile boolean personal=true,approve=true,write=true,failAudit=false,failEffects=false;
    volatile ConversationPolicy.ReadScope read=ConversationPolicy.ReadScope.TEAM;
    @BeforeAll static void loadFixture()throws Exception{
        fixtures=JSON.readTree(Files.readString(Path.of("..","docs","qa","ATTENDANCE-FIXTURES.json")));
        assertThat(fixtures.get("fixtureVersion").asInt()).isEqualTo(1);
        assertThat(fixtures.get("synthetic").asBoolean()).isTrue();
        assertThat(fixtures.get("clock").get("epoch").asText()).isEqualTo(NOW.toString());
    }
    @BeforeEach void reset(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/message_a205_test"))
            throw new IllegalStateException("Disposable PostgreSQL required");
        var admin=new JdbcTemplate(new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()));
        String schema="a205_case_"+SCHEMA.incrementAndGet();
        admin.execute("create schema "+schema);
        var ds=new DriverManagerDataSource(DB.getJdbcUrl()+(DB.getJdbcUrl().contains("?")?"&":"?")+"currentSchema="+schema,DB.getUsername(),DB.getPassword());
        jdbc=new JdbcTemplate(ds);tm=new DataSourceTransactionManager(ds);repo=new MessageRepository(jdbc);
        MessageTestSchema.create(jdbc);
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
        for(JsonNode n:fixtures.get("seed").get("identities"))
            jdbc.update("insert into channel_identities values (?,?,null,?)",UUID.fromString(n.get("id").asText()),
                refs.get(n.get("channelRef").asText()),n.get("externalIdentityRef").asText());
        seed(C1,OFFICIAL,I1,A,OWNER,E1);seed(CP,PERSONAL,IP,A,OWNER,EP);seed(C2,INSTAGRAM,I2,B,OTHER,E2);
        as(OWNER);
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
            public void success(Event e){if(failAudit)throw new IllegalStateException("fixture rollback");record(e);}
            public void deniedOrFailed(Event e){assertThat(e.targetId()).isNull();assertThat(e.protectedMetadata()).isEmpty();record(e);}
        };
        MessageStore.Effects effects=new MessageStore.Effects(){
            public void inbound(Conversation c,Message m){effect(m,"inbound");}
            public void queued(Conversation c,Message m){effect(m,"queued");}
            public void delivery(Conversation c,Message old,Message m){effect(m,"delivery");}
        };
        MessageWritePolicy writes=new MessageWritePolicy(){
            public boolean inbound(Conversation c,ChannelRef ch,Inbound i){return write;}
            public boolean outbound(Conversation c,ChannelRef ch,Outbound o){return write;}
            public boolean delivery(Conversation c,ChannelRef ch,Message m,DeliveryUpdate u){return write;}
        };
        store=new MessageStore(repo,audit,effects,writes,CLOCK,JSON);
        history=new MessageHistoryService(repo,access,conversationPolicy,(p,c)->approve,sessions,audit,new IdentityCursor(new byte[32]),CLOCK,tm);
    }
    void seed(UUID conv,UUID channel,UUID identity,UUID team,UUID assignee,UUID ep){
        Timestamp t=Timestamp.from(NOW);
        jdbc.update("insert into conversations values (?,?,?,null,null,?,?,'IN_PROGRESS',0,?,?,?,?,null,null,null)",conv,channel,identity,team,assignee,ep,t,t,t);
        jdbc.update("insert into conversation_episodes values (?,?)",ep,conv);
    }
    void as(UUID actor){if(actor==null)principal.remove();else principal.set(new Principal(actor,0));}
    @AfterEach void clear(){principal.remove();}
    void record(Event e){jdbc.update("insert into message_test_audit values (?,?,?,?,?,?)",e.actorId(),e.action(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId());}
    void effect(Message m,String kind){
        if(failEffects)throw new IllegalStateException("fixture effect failure");
        jdbc.update("insert into message_test_effects values (?,?)",m.id(),kind);
    }
    <T>T inTx(Supplier<T> body){return new TransactionTemplate(tm).execute(t->body.get());}
    int count(String table){return jdbc.queryForObject("select count(*) from "+table,Integer.class);}
    void status(int expected,Runnable task){assertThat(assertThrows(IdentityException.class,task::run).status()).isEqualTo(expected);}
    String external(UUID id){return jdbc.queryForObject("select external_identity_ref from channel_identities where id=?",String.class,id);}
    Inbound inbound(UUID channel,UUID identity,String provider,String source,Instant at,String text){
        return new Inbound(channel,provider,source,at,external(identity),MessageType.TEXT,null,text);
    }
    AppendResult append(UUID c,UUID ep,Inbound in){return inTx(()->store.appendInbound(c,ep,in,UUID.randomUUID()));}
    Outbound command(UUID message){return new Outbound(message,C1,E1,ActorType.HUMAN,OWNER,MessageType.TEXT,"fixture: reply");}
    Message delivery(UUID message,Status state,String provider,Instant accepted,Instant occurred,String code){
        return inTx(()->store.updateDelivery(C1,message,new DeliveryUpdate(state,provider,accepted,occurred,code),UUID.randomUUID()));
    }
    JsonNode fixture(String id){
        for(JsonNode n:fixtures.get("cases"))if(id.equals(n.get("id").asText()))return n;
        throw new AssertionError("Missing fixture "+id);
    }
    @Test void approvedInboxNeverExposesOfferedMessagesBeforeAcceptOrAfterReassignment(){
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){record(e);}public void deniedOrFailed(Event e){record(e);}};
        var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){public void put(UUID i,byte[] b){throw new AssertionError();}public Optional<byte[]> get(UUID i,long max){throw new AssertionError();}};
        var grants=new java.util.concurrent.atomic.AtomicReference<Set<UUID>>(Set.of());
        var facade=com.atlantic.crm.conversation.AttendanceReadServices.approved(jdbc,p->grants.get(),sessions,audit,new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        append(C1,E1,inbound(OFFICIAL,I1,"approved-inbox-1",null,NOW,"synthetic first"));
        append(C1,E1,inbound(OFFICIAL,I1,"approved-inbox-2",null,NOW,"synthetic second"));
        append(CP,EP,inbound(PERSONAL,IP,"approved-inbox-3",null,NOW,"synthetic personal"));
        jdbc.update("update conversations set state='WAITING' where id=?",C1);
        status(403,()->facade.history(C1,1,null));
        jdbc.update("update conversations set assignee_id=null where id=?",C1);
        status(404,()->facade.history(C1,1,null));
        jdbc.update("update conversations set assignee_id=?,state='IN_PROGRESS' where id=?",OWNER,C1);
        var first=facade.history(C1,1,null);assertThat(first.nextCursor()).isNotNull();
        assertThat(facade.history(C1,1,first.nextCursor()).items()).hasSize(1);
        status(404,()->facade.history(CP,1,null));status(404,()->facade.history(C2,1,null));
        grants.set(Set.of(PERSONAL));assertThat(facade.history(CP,1,null).items()).hasSize(1);
        grants.set(Set.of());status(404,()->facade.history(CP,1,null));
        jdbc.update("update conversations set assignee_id=? where id=?",AGENT2,C1);
        status(404,()->facade.history(C1,1,first.nextCursor()));
        as(AGENT2);assertThat(facade.history(C1,10,null).items()).hasSize(2);
        status(400,()->facade.history(C1,1,first.nextCursor()));
        jdbc.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='message.read')",Timestamp.from(NOW),SELLER_ROLE);
        status(403,()->facade.history(C1,1,null));
    }

    @Test void readOnlyFacadeHistoryReauthorizesPaginationAndPersonalChannels(){
        var approval=new java.util.concurrent.atomic.AtomicReference<com.atlantic.crm.conversation.AttendanceReadAccess.Decision>();
        var sessions=new Sessions(){
            public Principal current(){return principal.get();}
            public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}
        };
        var audit=new Audit(){
            public void success(Event e){record(e);}
            public void deniedOrFailed(Event e){
                assertThat(e.targetId()).isNull();
                assertThat(e.protectedMetadata()).isEmpty();
                record(e);
            }
        };
        var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){
            public void put(UUID i,byte[] b){throw new AssertionError("read facade must never write storage");}
            public Optional<byte[]> get(UUID i,long max){throw new AssertionError("message history must never read attachments");}
        };
        var facade=new com.atlantic.crm.conversation.AttendanceReadServices(jdbc,
            p->Optional.ofNullable(approval.get()),sessions,audit,new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        append(C1,E1,inbound(OFFICIAL,I1,"facade-1",null,NOW,"synthetic first"));
        append(C1,E1,inbound(OFFICIAL,I1,"facade-2",null,NOW,"synthetic second"));
        append(CP,EP,inbound(PERSONAL,IP,"facade-3",null,NOW,"synthetic personal"));
        append(C2,E2,inbound(INSTAGRAM,I2,"facade-4",null,NOW,"synthetic foreign"));
        int rows=count("messages"),effects=count("message_test_effects");
        Set<String> caps=Set.copyOf(CAPS);
        status(404,()->facade.history(C1,1,null));
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,
            ConversationPolicy.ReadScope.OWN,caps,Set.of()));
        var first=facade.history(C1,1,null);
        assertThat(first.items()).extracting(Message::sequence).containsExactly(1L);
        assertThat(first.nextCursor()).isNotNull();
        var second=facade.history(C1,1,first.nextCursor());
        assertThat(second.items()).extracting(Message::sequence).containsExactly(2L);
        assertThat(second.nextCursor()).isNull();
        status(404,()->facade.history(CP,1,null));status(404,()->facade.history(C2,1,null));
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,
            ConversationPolicy.ReadScope.OWN,caps,Set.of(OWNER)));
        status(400,()->facade.history(C1,1,first.nextCursor()));
        assertThat(facade.history(CP,1,null).items()).hasSize(1);
        as(MANAGER);
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(MANAGER,0),A,
            ConversationPolicy.ReadScope.TEAM,caps,Set.of()));
        assertThat(facade.history(C1,10,null).items()).hasSize(2);
        status(404,()->facade.history(CP,10,null));status(404,()->facade.history(C2,10,null));
        as(OWNER);
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,
            ConversationPolicy.ReadScope.OWN,Set.of("channel.read","conversation.read"),Set.of()));
        status(403,()->facade.history(C1,1,first.nextCursor()));
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,
            ConversationPolicy.ReadScope.OWN,caps,Set.of()));
        jdbc.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='message.read')",Timestamp.from(NOW),SELLER_ROLE);
        status(403,()->facade.history(C1,1,first.nextCursor()));
        assertThat(count("messages")).isEqualTo(rows);
        assertThat(count("message_test_effects")).isEqualTo(effects);
    }

    @Test void explicitReadCompositionUsesCurrentPersistedScopeAndNeverGrantsWrites(){
        var approval=new java.util.concurrent.atomic.AtomicReference<com.atlantic.crm.conversation.AttendanceReadAccess.Decision>();
        var access=new com.atlantic.crm.conversation.AttendanceReadAccess(jdbc,p->Optional.ofNullable(approval.get()));
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){record(e);}public void deniedOrFailed(Event e){record(e);}};
        var service=new MessageHistoryService(repo,access,access,access,sessions,audit,new IdentityCursor(new byte[32]),CLOCK,tm);
        append(C1,E1,inbound(OFFICIAL,I1,"policy-1",null,NOW,"synthetic policy content"));
        status(404,()->service.list(C1,20,null)); // persisted caps alone do not approve
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,Set.copyOf(CAPS),Set.of()));
        assertThat(service.list(C1,20,null).items()).hasSize(1);
        status(404,()->service.list(CP,20,null));status(404,()->service.list(C2,20,null));
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.OWN,Set.copyOf(CAPS),Set.of(OWNER)));
        assertThat(service.list(CP,20,null).items()).isEmpty();
        as(AGENT2);status(404,()->service.list(C1,20,null));as(OWNER);
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.TEAM,Set.copyOf(CAPS),Set.of(OWNER)));
        status(404,()->service.list(C1,20,null)); // seller may not gain TEAM through explicit policy
        approval.set(new com.atlantic.crm.conversation.AttendanceReadAccess.Decision(new Principal(OWNER,0),A,ConversationPolicy.ReadScope.ELIGIBLE_QUEUE,Set.copyOf(CAPS),Set.of(OWNER)));
        jdbc.update("update conversations set assignee_id=null,state='WAITING' where id=?",C1);
        status(404,()->service.list(C1,20,null)); // queue metadata never implies content
        jdbc.update("update conversations set assignee_id=?,state='IN_PROGRESS' where id=?",OWNER,C1);
        var c=inTx(()->repo.conversation(C1,false).orElseThrow());
        assertThat(inTx(()->access.approved(principal.get(),"conversation.transfer",c))).isFalse();
        assertThat(inTx(()->access.create(principal.get(),c))).isFalse();
        assertThat(inTx(()->access.rules(principal.get(),c))).isEmpty();
        jdbc.update("update role_permissions set revoked_at=? where permission_id=(select id from permissions where code='message.read')",Timestamp.from(NOW));
        status(403,()->service.list(C1,20,null));
        jdbc.update("update users set authz_version=1 where id=?",OWNER);status(401,()->service.list(C1,20,null));
    }
    @Test void concurrentDuplicateF02StorageOnly()throws Exception{
        JsonNode step=fixture("F02").get("steps").get(0);
        int copies=step.get("parallelCopies").asInt();
        Inbound input=inbound(OFFICIAL,I1,step.get("providerMessageId").asText(),step.get("sourceEventId").asText(),
            NOW.plusSeconds(step.get("occurredAtOffset").asLong()),step.get("text").asText());
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of());
        Inbound normalized=(Inbound)fake.normalizeInbound(new VerifiedEnvelope(OFFICIAL,1,List.of(input))).getFirst();
        ExecutorService pool=Executors.newFixedThreadPool(copies);CyclicBarrier gate=new CyclicBarrier(copies);
        try{
            List<Future<AppendResult>> results=new ArrayList<>();
            for(int i=0;i<copies;i++)results.add(pool.submit(()->{gate.await(20,TimeUnit.SECONDS);return append(C1,E1,normalized);}));
            List<AppendResult> rows=new ArrayList<>();for(var f:results)rows.add(f.get(60,TimeUnit.SECONDS));
            assertThat(rows.stream().filter(r->!r.duplicate()).count()).isEqualTo(1);
            assertThat(rows.stream().map(r->r.message().id()).distinct().count()).isEqualTo(1);
        }finally{pool.shutdown();assertThat(pool.awaitTermination(60,TimeUnit.SECONDS)).isTrue();}
        assertThat(count("messages")).isEqualTo(1);assertThat(count("message_events")).isEqualTo(1);
        assertThat(count("message_inbound_keys")).isEqualTo(1);assertThat(count("message_test_effects")).isEqualTo(1);
        assertThat(fake.dispatchCalls()).isZero();
    }
    @Test void equalTextDistinctIdsAndConflictingDuplicateF03StorageOnly(){
        JsonNode steps=fixture("F03").get("steps");
        for(int i=0;i<2;i++){
            JsonNode st=steps.get(i);
            append(C1,E1,inbound(OFFICIAL,I1,st.get("providerMessageId").asText(),st.get("sourceEventId").asText(),
                NOW.plusSeconds(st.get("occurredAtOffset").asLong()),st.get("text").asText()));
        }
        JsonNode st=steps.get(2);
        status(409,()->append(C1,E1,inbound(OFFICIAL,I1,st.get("providerMessageId").asText(),st.get("sourceEventId").asText(),
            NOW.plusSeconds(st.get("occurredAtOffset").asLong()),st.get("text").asText())));
        assertThat(count("messages")).isEqualTo(2);assertThat(count("message_events")).isEqualTo(2);
        assertThat(history.list(C1,50,null).items()).extracting(Message::text).containsExactly("fixture: equal","fixture: equal");
    }
    @Test void sequenceOrderIsNotProviderTimeAndCursorScoped(){
        Message a=append(C1,E1,inbound(OFFICIAL,I1,"a","e-a",NOW.plusSeconds(5),"fixture: first")).message();
        Message b=append(C1,E1,inbound(OFFICIAL,I1,"b","e-b",NOW,"fixture: late")).message();
        assertThat(a.sequence()).isEqualTo(1);assertThat(b.sequence()).isEqualTo(2);
        Page page=history.list(C1,1,null);assertThat(page.items()).containsExactly(a);
        assertThat(history.list(C1,1,page.nextCursor()).items()).containsExactly(b);
        assertThat(history.list(C1,1,page.nextCursor()).nextCursor()).isNull();
        status(400,()->history.list(C1,2,page.nextCursor()));
        status(400,()->history.list(CP,1,page.nextCursor()));
        as(MANAGER);status(400,()->history.list(C1,1,page.nextCursor()));
    }
    @Test void providerAndSourceScopedByChannel(){
        Inbound a=inbound(OFFICIAL,I1,"same","same-event",NOW,"fixture: a");
        append(C1,E1,a);
        assertThat(append(C2,E2,inbound(INSTAGRAM,I2,"same","same-event",NOW,"fixture: b")).duplicate()).isFalse();
        assertThat(append(C1,E1,inbound(OFFICIAL,I1,"same","different-event",NOW,"fixture: a")).duplicate()).isTrue();
        status(409,()->append(C1,E1,inbound(OFFICIAL,I1,"new","different-event",NOW,"fixture: a")));
        assertThat(count("messages")).isEqualTo(2);assertThat(count("message_inbound_keys")).isEqualTo(3);
    }
    @Test void invalidConversationChannelAndEpisodeFail(){
        Inbound a=inbound(OFFICIAL,I1,"a",null,NOW,"fixture: a");
        status(404,()->append(id(999),E1,a));status(404,()->append(CP,EP,a));
        status(409,()->append(C1,id(999),a));assertThat(count("messages")).isZero();
        write=false;status(403,()->append(C1,E1,a));assertThat(count("messages")).isZero();
    }
    @Test void noReopenOrMetricMutationForDuplicate(){
        Inbound a=inbound(OFFICIAL,I1,"a","e",NOW,"fixture: a");
        Message original=append(C1,E1,a).message();
        jdbc.update("update conversations set state='CLOSED',closed_at=? where id=?",Timestamp.from(NOW),C1);
        assertThat(append(C1,E1,a)).isEqualTo(new AppendResult(original,true));
        status(409,()->append(C1,E1,inbound(OFFICIAL,I1,"b","e2",NOW,"fixture: new")));
        assertThat(jdbc.queryForObject("select state from conversations where id=?",String.class,C1)).isEqualTo("CLOSED");
        assertThat(count("message_events")).isEqualTo(1);assertThat(count("message_test_effects")).isEqualTo(1);
    }
    private record OutboxFixture(FakeMessageOutbox service,FakeCommunicationAdapter adapter,
        java.util.concurrent.atomic.AtomicReference<Instant> time,
        java.util.concurrent.atomic.AtomicReference<FakeMessageOutbox.WorkerGrant> worker,
        java.util.concurrent.atomic.AtomicBoolean approval){}
    private OutboxFixture outboxFixture()throws Exception{
        jdbc.execute(new org.springframework.core.io.ClassPathResource("message/outbox-test-schema.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        jdbc.execute(new org.springframework.core.io.ClassPathResource("db/migration/V6__idempotency.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        UUID cap=UUID.randomUUID();jdbc.update("insert into permissions values (?,?)",cap,"message.send");
        jdbc.update("insert into role_permissions values (?,?,null),(?,?,null),(?,?,null)",SELLER_ROLE,cap,MANAGER_ROLE,cap,MASTER_ROLE,cap);
        var time=new java.util.concurrent.atomic.AtomicReference<>(NOW);
        var worker=new java.util.concurrent.atomic.AtomicReference<>(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,0,true,Set.of(A)));
        var approval=new java.util.concurrent.atomic.AtomicBoolean(true);
        var clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return time.get();}};
        var adapter=new FakeCommunicationAdapter(clock,Map.of());
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){if(failAudit&&e.action().equals("message.accepted"))throw new IllegalStateException("synthetic failure");record(e);}public void deniedOrFailed(Event e){record(e);}};
        var service=new FakeMessageOutbox(jdbc,p->Set.of(),sessions,audit,(p,c,ch)->approval.get(),()->Optional.ofNullable(worker.get()),
            (c,old,m)->effect(m,"accepted"),adapter,clock,JSON,tm);
        return new OutboxFixture(service,adapter,time,worker,approval);
    }
    private UUID queued(OutboxFixture f,String key){return JSON.readValue(f.service().enqueue(C1,E1,"synthetic text",key).json(),FakeMessageOutbox.Queued.class).messageId();}
    private FakeMessageOutbox withAdapter(OutboxFixture f,FakeCommunicationAdapter adapter,Clock clock){
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){record(e);}public void deniedOrFailed(Event e){record(e);}};
        return new FakeMessageOutbox(jdbc,p->Set.of(),sessions,audit,(p,c,ch)->f.approval().get(),()->Optional.ofNullable(f.worker().get()),
            (c,old,m)->effect(m,"accepted"),adapter,clock,JSON,tm);
    }
    private Clock outboxClock(OutboxFixture f){return new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return f.time().get();}};}
    @Test void a210ConfirmedRejectionsBackoffAndFiveAttemptLimit()throws Exception{
        var f=outboxFixture();UUID id=queued(f,"retry-limit");var clock=outboxClock(f);
        var adapter=new FakeCommunicationAdapter(clock,Map.of(id.toString(),Collections.nCopies(5,FakeCommunicationAdapter.Outcome.RETRYABLE_REJECTED)));
        var s=withAdapter(f,adapter,clock);
        for(int i=1;i<=5;i++){
            var result=s.processNext().orElseThrow();assertThat(result.attempts()).isEqualTo(i);
            assertThat(result.state()).isEqualTo(i<5?"PENDING":"DEAD");
            if(i<5){
                var next=jdbc.queryForObject("select next_at from message_outbox where message_id=?",Timestamp.class,id).toInstant();
                assertThat(Duration.between(clock.instant(),next).getSeconds()).isBetween(1L,60L);
                assertThat(s.processNext()).isEmpty();f.time().set(next);
            }
        }
        assertThat(s.processNext()).isEmpty();assertThat(s.recoverExpired()).isEmpty();
        assertThat(adapter.dispatchCalls()).isEqualTo(5);assertThat(adapter.acceptedCount()).isZero();
        assertThat(jdbc.queryForObject("select failure_code from message_outbox",String.class)).isEqualTo("RETRY_LIMIT");
        assertThat(jdbc.queryForObject("select status from messages where id=?",String.class,id)).isEqualTo("FAILED_FINAL");
    }
    @Test void a210LeaseLostDuringTransportFencesStaleCompletionAndNeverRedispatches()throws Exception{
        var f=outboxFixture();UUID id=queued(f,"slow-transport");var clock=outboxClock(f);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        Clock transport=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}
            public Instant instant(){entered.countDown();try{if(!release.await(20,TimeUnit.SECONDS))throw new IllegalStateException("fixture timeout");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return f.time().get();}};
        var adapter=new FakeCommunicationAdapter(transport,Map.of());
        var s=withAdapter(f,adapter,clock);var pool=Executors.newSingleThreadExecutor();
        try{
            var pending=pool.submit(()->s.processNext());
            assertThat(entered.await(20,TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("select state from message_outbox",String.class)).isEqualTo("PROCESSING");
            f.time().set(NOW.plusSeconds(31));
            assertThat(s.recoverExpired().orElseThrow().state()).isEqualTo("UNKNOWN");
            assertThat(s.processNext()).isEmpty();
            release.countDown();
            var stale=assertThrows(ExecutionException.class,()->pending.get(20,TimeUnit.SECONDS));
            assertThat(stale.getCause()).isInstanceOf(IdentityException.class);
            assertThat(s.reconcile(id).orElseThrow().state()).isEqualTo("DONE");
            assertThat(s.reconcile(id)).isEmpty();assertThat(s.processNext()).isEmpty();
            assertThat(adapter.dispatchCalls()).isEqualTo(1);assertThat(adapter.acceptedCount()).isEqualTo(1);
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void a210ActualAmbiguousAdapterResultReconcilesAfterRevocationOfHumanSender()throws Exception{
        var f=outboxFixture();UUID id=queued(f,"ambiguous");var clock=outboxClock(f);
        var adapter=new FakeCommunicationAdapter(clock,Map.of(id.toString(),List.of(FakeCommunicationAdapter.Outcome.ACCEPTED_THEN_TIMEOUT)));
        var s=withAdapter(f,adapter,clock);
        assertThat(s.processNext().orElseThrow().state()).isEqualTo("UNKNOWN");
        jdbc.update("update users set authz_version=1 where id=?",OWNER);
        assertThat(s.processNext()).isEmpty();
        assertThat(s.reconcile(id).orElseThrow().state()).isEqualTo("DONE");
        assertThat(adapter.dispatchCalls()).isEqualTo(1);assertThat(count("message_test_effects")).isEqualTo(1);
    }

    @Test void a210QueueIdempotencyLeaseAndAudit()throws Exception{
        var f=outboxFixture();UUID id=queued(f,"a210-key");
        assertThat(queued(f,"a210-key")).isEqualTo(id);
        status(409,()->f.service().enqueue(C1,E1,"different","a210-key"));
        assertThat(count("message_outbox")).isEqualTo(1);assertThat(count("messages")).isEqualTo(1);
        assertThat(count("idempotency_records")).isEqualTo(1);
        assertThat(f.service().processNext().orElseThrow().state()).isEqualTo("DONE");
        assertThat(f.service().processNext()).isEmpty();assertThat(f.adapter().dispatchCalls()).isEqualTo(1);
        assertThat(jdbc.queryForList("select action from message_outbox_events order by aggregate_version",String.class))
            .containsExactly("QUEUED","LEASED","LEASE_RENEWED","ACCEPTED");
        assertThat(jdbc.queryForObject("select status from messages where id=?",String.class,id)).isEqualTo("SENT");
        assertThat(count("message_test_effects")).isEqualTo(1);
    }
    @Test void a210ConcurrentProcessorsSingleDispatch()throws Exception{
        var f=outboxFixture();queued(f,"race");
        var pool=Executors.newFixedThreadPool(2);var gate=new CyclicBarrier(2);
        try{
            var a=pool.submit(()->{gate.await();return f.service().processNext();});
            var b=pool.submit(()->{gate.await();return f.service().processNext();});
            assertThat(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)).stream().filter(Optional::isPresent).count()).isEqualTo(1);
            assertThat(f.adapter().dispatchCalls()).isEqualTo(1);
        }finally{pool.shutdownNow();}
    }
    @Test void a210CrashAfterAcceptanceExpiresToUnknownAndReconcilesWithoutResend()throws Exception{
        var f=outboxFixture();UUID id=queued(f,"crash");failAudit=true;
        assertThrows(IllegalStateException.class,()->f.service().processNext());
        assertThat(f.adapter().acceptedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state from message_outbox",String.class)).isEqualTo("PROCESSING");
        assertThat(count("message_test_effects")).isZero();assertThat(f.service().recoverExpired()).isEmpty();
        f.time().set(NOW.plusSeconds(31));failAudit=false;
        assertThat(f.service().recoverExpired().orElseThrow().state()).isEqualTo("UNKNOWN");
        assertThat(f.service().processNext()).isEmpty();
        assertThat(f.service().reconcile(id).orElseThrow().state()).isEqualTo("DONE");
        assertThat(f.service().reconcile(id)).isEmpty();
        assertThat(f.adapter().dispatchCalls()).isEqualTo(1);assertThat(count("message_test_effects")).isEqualTo(1);
    }
    @Test void a210ExpiredLeaseWithoutProofNeverResends()throws Exception{
        var f=outboxFixture();UUID id=queued(f,"lost");
        inTx(()->{
            store.updateDelivery(C1,id,new DeliveryUpdate(Status.SENDING,null,null,NOW,null),UUID.randomUUID());
            var repo=new JdbcMessageOutbox(jdbc);var old=repo.get(id,true).orElseThrow();
            var leased=repo.update(old,JdbcMessageOutbox.State.PROCESSING,1,null,UUID.randomUUID(),NOW.plusSeconds(30),null);
            repo.event(leased,FakeMessageOutbox.WORKER,0,"LEASED",NOW);return true;
        });
        f.time().set(NOW.plusSeconds(31));
        assertThat(f.service().recoverExpired().orElseThrow().state()).isEqualTo("UNKNOWN");
        assertThat(f.service().reconcile(id)).isEmpty();assertThat(f.service().processNext()).isEmpty();
        assertThat(f.adapter().dispatchCalls()).isZero();
    }
    @Test void a210RevocationAndReassignmentDenyReplayAndDispatch()throws Exception{
        var f=outboxFixture();queued(f,"revoked");
        f.approval().set(false);status(403,()->queued(f,"revoked"));
        assertThat(f.service().processNext().orElseThrow().state()).isEqualTo("DEAD");assertThat(f.adapter().dispatchCalls()).isZero();
        f.approval().set(true);queued(f,"transfer");
        jdbc.update("update conversations set assignee_id=? where id=?",AGENT2,C1);
        status(403,()->queued(f,"transfer"));
        assertThat(f.service().processNext().orElseThrow().failureCode()).isEqualTo("AUTHORIZATION_REVOKED");
        assertThat(f.adapter().dispatchCalls()).isZero();
    }
    @Test void a210ChannelUnavailableDefersAndWorkerRevocationDenies()throws Exception{
        var f=outboxFixture();queued(f,"unavailable");
        jdbc.update("update channels set state='UNAVAILABLE' where id=?",OFFICIAL);
        var deferred=f.service().processNext().orElseThrow();assertThat(deferred.state()).isEqualTo("PENDING");assertThat(deferred.attempts()).isZero();
        assertThat(f.service().processNext()).isEmpty();assertThat(f.adapter().dispatchCalls()).isZero();
        f.time().set(NOW.plusSeconds(61));jdbc.update("update channels set state='ENABLED' where id=?",OFFICIAL);
        f.worker().set(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,1,false,Set.of(A)));
        status(403,()->f.service().processNext());
        f.worker().set(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,2,true,Set.of(B)));
        assertThat(f.service().processNext()).isEmpty();
        f.worker().set(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,3,true,Set.of(A)));
        assertThat(f.service().processNext().orElseThrow().state()).isEqualTo("DONE");
    }
    @Test void a210NoImplicitPersonalOrMasterOrClosedSend()throws Exception{
        var f=outboxFixture();
        status(403,()->f.service().enqueue(CP,EP,"private","private"));
        jdbc.update("update conversations set state='CLOSED' where id=?",C1);
        status(403,()->queued(f,"closed"));
        jdbc.update("update conversations set state='IN_PROGRESS' where id=?",C1);
        jdbc.update("update user_roles set role_id=? where user_id=?",MASTER_ROLE,OWNER);
        status(403,()->queued(f,"master"));assertThat(count("messages")).isZero();
    }

    @Test void staleQueuedHumanCommandCannotReplayOrStartDispatch(){
        UUID message=id(101);Outbound cmd=command(message);
        var first=inTx(()->store.appendOutbound(cmd,id(201)));
        assertThat(first.message().status()).isEqualTo(Status.QUEUED);
        jdbc.update("update conversations set state='WAITING' where id=?",C1);
        status(409,()->inTx(()->store.appendOutbound(cmd,id(202))));
        status(409,()->delivery(message,Status.SENDING,null,null,NOW,null));
        jdbc.update("update conversations set assignee_id=?,state='IN_PROGRESS' where id=?",AGENT2,C1);
        status(403,()->delivery(message,Status.SENDING,null,null,NOW,null));
        status(403,()->inTx(()->store.appendOutbound(cmd,id(202))));
        jdbc.update("update conversations set assignee_id=? where id=?",OWNER,C1);
        jdbc.update("update channels set state='UNAVAILABLE' where id=?",OFFICIAL);
        status(503,()->delivery(message,Status.SENDING,null,null,NOW,null));
        write=false;status(403,()->delivery(message,Status.SENDING,null,null,NOW,null));write=true;
        assertThat(count("message_events")).isEqualTo(1);
        assertThat(count("message_test_effects")).isEqualTo(1);
        jdbc.update("update channels set state='ENABLED' where id=?",OFFICIAL);
        assertThat(delivery(message,Status.SENDING,null,null,NOW,null).status()).isEqualTo(Status.SENDING);
    }
    @Test void retryNeedsCurrentAcceptedAssignmentButLateReceiptRemainsHistorical(){
        UUID retry=id(101),late=id(102);
        inTx(()->store.appendOutbound(command(retry),id(201)));
        delivery(retry,Status.SENDING,null,null,NOW,null);
        delivery(retry,Status.FAILED_RETRYABLE,null,null,NOW,"SIMULATED_TRANSIENT");
        inTx(()->store.appendOutbound(command(late),id(202)));
        delivery(late,Status.SENDING,null,null,NOW,null);
        jdbc.update("update conversations set state='WAITING',assignee_id=? where id=?",AGENT2,C1);
        status(403,()->delivery(retry,Status.QUEUED,null,null,NOW.plusSeconds(1),null));
        assertThat(delivery(late,Status.UNKNOWN,null,null,NOW.plusSeconds(1),"SIMULATED_TIMEOUT").status()).isEqualTo(Status.UNKNOWN);
        status(409,()->delivery(late,Status.QUEUED,null,null,NOW.plusSeconds(2),null));
        var accepted=delivery(late,Status.DELIVERED,"fake-late",NOW.plusSeconds(1),NOW.plusSeconds(3),null);
        assertThat(accepted.status()).isEqualTo(Status.DELIVERED);
        int before=count("message_events");
        assertThat(delivery(late,Status.SENT,"fake-late",NOW.plusSeconds(1),NOW.plusSeconds(2),null)).isEqualTo(accepted);
        assertThat(count("message_events")).isEqualTo(before);
        assertThat(jdbc.queryForObject("select state from conversations where id=?",String.class,C1)).isEqualTo("WAITING");
    }
    @Test void sharedAuditPersistsMinimalMessageEventsAndRollsBackWithEffect(){
        jdbc.execute("create table audit_events(id uuid primary key,actor_user_id uuid,actor_type text not null,action text not null,target_type text not null,target_id uuid,outcome text not null,reason_code text,correlation_id uuid not null,created_at timestamptz not null,metadata jsonb not null)");
        var actual=new com.atlantic.crm.shared.JdbcIdentityAudit(jdbc,JSON);
        var effects=new MessageStore.Effects(){
            public void inbound(Conversation c,Message m){effect(m,"inbound");}
            public void queued(Conversation c,Message m){effect(m,"queued");}
            public void delivery(Conversation c,Message old,Message m){effect(m,"delivery");}
        };
        var policy=new MessageWritePolicy(){
            public boolean inbound(Conversation c,ChannelRef ch,Inbound i){return write;}
            public boolean outbound(Conversation c,ChannelRef ch,Outbound o){return write;}
            public boolean delivery(Conversation c,ChannelRef ch,Message m,DeliveryUpdate d){return write;}
        };
        var audited=new MessageStore(repo,actual,effects,policy,CLOCK,JSON);
        var input=inbound(OFFICIAL,I1,"synthetic-private-provider","synthetic-event",NOW,"synthetic private text");
        failEffects=true;assertThrows(IllegalStateException.class,()->inTx(()->audited.appendInbound(C1,E1,input,id(201))));
        assertThat(count("audit_events")).isZero();assertThat(count("messages")).isZero();
        failEffects=false;
        var first=inTx(()->audited.appendInbound(C1,E1,input,id(201)));
        assertThat(inTx(()->audited.appendInbound(C1,E1,input,id(202))).duplicate()).isTrue();
        var out=inTx(()->audited.appendOutbound(command(id(101)),id(203)));
        assertThat(count("audit_events")).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from audit_events where target_type='MESSAGE' and metadata='{}'::jsonb",Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select actor_type from audit_events where target_id=?",String.class,first.message().id())).isEqualTo("ANONYMOUS");
        assertThat(jdbc.queryForObject("select actor_user_id from audit_events where target_id=?",UUID.class,out.message().id())).isEqualTo(OWNER);
        assertThat(jdbc.queryForObject("select string_agg(metadata::text,' ') from audit_events",String.class)).doesNotContain("synthetic private text","synthetic-private-provider");
    }
    @Test void approvedHistoryCursorInvalidatedByConversationVersionChange(){
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){record(e);}public void deniedOrFailed(Event e){record(e);}};
        var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){public void put(UUID i,byte[] b){throw new AssertionError();}public Optional<byte[]> get(UUID i,long max){throw new AssertionError();}};
        var facade=com.atlantic.crm.conversation.AttendanceReadServices.approved(jdbc,p->Set.of(),sessions,audit,new IdentityCursor(new byte[32]),storage,CLOCK,JSON,tm);
        append(C1,E1,inbound(OFFICIAL,I1,"cursor-1",null,NOW,"first"));
        append(C1,E1,inbound(OFFICIAL,I1,"cursor-2",null,NOW,"second"));
        var page=facade.history(C1,1,null);assertThat(page.nextCursor()).isNotNull();
        jdbc.update("update conversations set version=version+1 where id=?",C1);
        status(400,()->facade.history(C1,1,page.nextCursor()));
        assertThat(facade.history(C1,1,null).items()).hasSize(1);
        jdbc.update("update conversations set assignee_id=? where id=?",AGENT2,C1);
        status(404,()->facade.history(C1,1,page.nextCursor()));
    }

    @Test void outboundIdempotentAndProofOfAcceptance(){
        UUID message=id(101);Outbound cmd=command(message);
        AppendResult first=inTx(()->store.appendOutbound(cmd,id(201)));
        assertThat(first.message().status()).isEqualTo(Status.QUEUED);
        assertThat(inTx(()->store.appendOutbound(cmd,id(202))).duplicate()).isTrue();
        status(409,()->inTx(()->store.appendOutbound(new Outbound(message,C1,E1,ActorType.HUMAN,OWNER,MessageType.TEXT,"different"),id(203))));
        assertThat(delivery(message,Status.SENDING,null,null,NOW,null).status()).isEqualTo(Status.SENDING);
        assertThat(delivery(message,Status.UNKNOWN,null,null,NOW.plusSeconds(1),"SIMULATED_TIMEOUT").status()).isEqualTo(Status.UNKNOWN);
        status(409,()->delivery(message,Status.SENT,null,null,NOW.plusSeconds(2),null));
        assertThat(delivery(message,Status.READ,"fake-out",NOW.plusSeconds(1),NOW.plusSeconds(3),null).status()).isEqualTo(Status.READ);
        assertThat(delivery(message,Status.SENT,"fake-out",NOW.plusSeconds(1),NOW.plusSeconds(1),null).status()).isEqualTo(Status.READ);
        assertThat(delivery(message,Status.FAILED_FINAL,null,null,NOW.plusSeconds(4),"LATE_FAILURE").status()).isEqualTo(Status.READ);
        assertThat(count("messages")).isEqualTo(1);assertThat(count("message_events")).isEqualTo(4);
        assertThat(history.list(C1,50,null).items().getFirst().acceptedAt()).isEqualTo(NOW.plusSeconds(1));
    }
    @Test void outboundPersonalAndForeignOwnerDenied(){
        status(403,()->inTx(()->store.appendOutbound(new Outbound(id(101),CP,EP,ActorType.HUMAN,AGENT2,MessageType.TEXT,"fixture: reply"),id(202))));
        status(403,()->inTx(()->store.appendOutbound(new Outbound(id(102),C1,E1,ActorType.HUMAN,OTHER,MessageType.TEXT,"fixture: reply"),id(202))));
        assertThat(count("messages")).isZero();
    }
    @Test void historyIsolationAndRevocation(){
        append(C1,E1,inbound(OFFICIAL,I1,"a",null,NOW,"fixture: official"));
        append(CP,EP,inbound(PERSONAL,IP,"p",null,NOW,"fixture: personal"));
        append(C2,E2,inbound(INSTAGRAM,I2,"b",null,NOW,"fixture: instagram"));
        assertThat(history.list(C1,50,null).items()).hasSize(1);
        assertThat(history.list(CP,50,null).items()).hasSize(1);
        status(404,()->history.list(C2,50,null));status(404,()->history.list(id(999),50,null));
        as(OTHER);status(404,()->history.list(C1,50,null));status(404,()->history.list(CP,50,null));
        assertThat(history.list(C2,50,null).items()).hasSize(1);
        as(AGENT2);status(404,()->history.list(CP,50,null));
        read=ConversationPolicy.ReadScope.OWN;status(404,()->history.list(C1,50,null));
        read=ConversationPolicy.ReadScope.ELIGIBLE_QUEUE;
        jdbc.update("update conversations set state='WAITING',assignee_id=null where id=?",C1);
        status(404,()->history.list(C1,50,null));
        as(OWNER);read=ConversationPolicy.ReadScope.TEAM;personal=false;
        status(404,()->history.list(CP,50,null));
        approve=false;status(404,()->history.list(C1,50,null));
        approve=true;
        jdbc.update("update users set authz_version=1 where id=?",OWNER);
        status(401,()->history.list(C1,50,null));as(null);status(401,()->history.list(C1,50,null));
        assertThat(jdbc.queryForObject("select count(*) from message_test_audit where outcome='DENIED' and target is not null",Integer.class)).isZero();
    }
    @Test void rollbackOnEffectOrAuditFailure(){
        Inbound a=inbound(OFFICIAL,I1,"a","e",NOW,"fixture: a");
        failEffects=true;assertThrows(IllegalStateException.class,()->append(C1,E1,a));
        assertThat(count("messages")).isZero();assertThat(count("message_inbound_keys")).isZero();
        failEffects=false;failAudit=true;assertThrows(IllegalStateException.class,()->append(C1,E1,a));
        assertThat(count("messages")).isZero();assertThat(count("message_test_effects")).isZero();
        assertThat(count("message_events")).isZero();assertThat(count("message_inbound_keys")).isZero();
        failAudit=false;assertThat(append(C1,E1,a).message().sequence()).isEqualTo(1);
    }
    @Test void internalIdsNeverExposeProviderOrStorageRef()throws Exception{
        Inbound image=new Inbound(OFFICIAL,"fake-provider-private","e",NOW,external(I1),MessageType.IMAGE,"fixture-private-ref",null);
        append(C1,E1,image);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new MessageController(history)).build();
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/conversations/"+C1+"/messages");
        String response=mvc.perform(request).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("fake-provider-private","fixture-private-ref","providerMessageId","commandHash","contentRef");
        assertThat(response).contains("IMAGE","RECEIVED");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/conversations/"+C1+"/messages").param("limit","101"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/conversations/"+C1+"/messages"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isMethodNotAllowed());
    }
    @Test void unavailableChannelBlocksQueueButNotLateReceipt(){
        UUID message=id(101);
        inTx(()->store.appendOutbound(command(message),id(201)));
        delivery(message,Status.SENDING,null,null,NOW,null);
        jdbc.update("update channels set state='UNAVAILABLE' where id=?",OFFICIAL);
        status(503,()->inTx(()->store.appendOutbound(command(id(102)),id(202))));
        assertThat(delivery(message,Status.SENT,"fake-out",NOW,NOW.plusSeconds(1),null).status()).isEqualTo(Status.SENT);
        assertThat(count("messages")).isEqualTo(1);
    }
    @Test void oldEpisodeDeliveryDoesNotMutateConversationLifecycle(){
        UUID message=id(101);
        inTx(()->store.appendOutbound(command(message),id(201)));
        delivery(message,Status.SENDING,null,null,NOW,null);
        UUID reopened=id(95);
        jdbc.update("insert into conversation_episodes values (?,?)",reopened,C1);
        jdbc.update("update conversations set episode_id=?,state='WAITING',assignee_id=null,version=version+2,waiting_since=? where id=?",reopened,Timestamp.from(NOW.plusSeconds(3)),C1);
        Message delivered=delivery(message,Status.READ,"fake-old",NOW.plusSeconds(1),NOW.plusSeconds(4),null);
        assertThat(delivered.episodeId()).isEqualTo(E1);
        assertThat(jdbc.queryForObject("select episode_id from conversations where id=?",UUID.class,C1)).isEqualTo(reopened);
        assertThat(jdbc.queryForObject("select first_human_response_at is null from conversations where id=?",Boolean.class,C1)).isTrue();
        assertThat(history.list(C1,50,null).items()).extracting(Message::episodeId).containsExactly(E1);
    }
    @Test void messageCapabilityRequiredIndependentlyOfConversationRead(){
        append(C1,E1,inbound(OFFICIAL,I1,"a",null,NOW,"fixture: text"));
        jdbc.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='message.read')",Timestamp.from(NOW),SELLER_ROLE);
        status(403,()->history.list(C1,50,null));
    }

    @Test void a210ProposalDocumentCandidateUsesExistingLeaseReplayAndReconciliation()throws Exception{
        var f=outboxFixture();var clock=outboxClock(f);
        var ref=new ProposalDocumentRef(UUID.randomUUID(),0,1,UUID.randomUUID(),"a".repeat(64));
        status(403,()->f.service().enqueueProposalDocument(C1,E1,ref,"disabled"));
        var allowed=new java.util.concurrent.atomic.AtomicBoolean(true);
        var links=new java.util.concurrent.atomic.AtomicInteger();
        var binding=new FakeMessageOutbox.DocumentBinding(){
            public void verify(Principal p,Conversation c,ChannelRef ch,ProposalDocumentRef r,UUID linked){
                if(!allowed.get()||!ref.equals(r)||!p.userId().equals(OWNER)||!c.id().equals(C1))throw new IdentityException(403,"FORBIDDEN");
                if(linked!=null)assertThat(jdbc.queryForObject("select content_ref from messages where id=?",String.class,linked)).isEqualTo(r.canonical());
            }
            public void link(Principal p,Conversation c,ChannelRef ch,ProposalDocumentRef r,UUID m,UUID correlation){
                verify(p,c,ch,r,m);links.incrementAndGet();
            }
        };
        var sessions=new Sessions(){public Principal current(){return principal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){record(e);}public void deniedOrFailed(Event e){record(e);}};
        var service=new FakeMessageOutbox(jdbc,p->Set.of(),sessions,audit,(p,c,ch)->f.approval().get(),()->Optional.ofNullable(f.worker().get()),
            (c,old,m)->effect(m,"accepted"),f.adapter(),clock,JSON,tm,binding);
        var receipt=service.enqueueProposalDocument(C1,E1,ref,"proposal-doc");
        UUID message=JSON.readValue(receipt.json(),FakeMessageOutbox.Queued.class).messageId();
        assertThat(service.enqueueProposalDocument(C1,E1,ref,"proposal-doc")).isEqualTo(receipt);
        assertThat(links.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select type from messages where id=?",String.class,message)).isEqualTo("DOCUMENT");
        assertThat(jdbc.queryForObject("select content_ref from messages where id=?",String.class,message)).isEqualTo(ref.canonical());
        var different=new ProposalDocumentRef(ref.proposalId(),0,2,ref.attachmentId(),ref.sha256());
        status(403,()->service.enqueueProposalDocument(C1,E1,different,"proposal-doc"));
        allowed.set(false);status(403,()->service.enqueueProposalDocument(C1,E1,ref,"proposal-doc"));
        assertThat(service.processNext().orElseThrow().state()).isEqualTo("DEAD");assertThat(f.adapter().dispatchCalls()).isZero();
        allowed.set(true);var next=service.enqueueProposalDocument(C1,E1,ref,"fresh-doc");
        UUID nextId=JSON.readValue(next.json(),FakeMessageOutbox.Queued.class).messageId();
        var ambiguous=new FakeCommunicationAdapter(clock,Map.of(nextId.toString(),List.of(FakeCommunicationAdapter.Outcome.ACCEPTED_THEN_TIMEOUT)));
        var worker=new FakeMessageOutbox(jdbc,p->Set.of(),sessions,audit,(p,c,ch)->f.approval().get(),()->Optional.ofNullable(f.worker().get()),
            (c,old,m)->effect(m,"accepted"),ambiguous,clock,JSON,tm,binding);
        assertThat(worker.processNext().orElseThrow().state()).isEqualTo("UNKNOWN");
        assertThat(worker.reconcile(nextId).orElseThrow().state()).isEqualTo("DONE");
        assertThat(worker.processNext()).isEmpty();assertThat(ambiguous.dispatchCalls()).isEqualTo(1);
    }
}

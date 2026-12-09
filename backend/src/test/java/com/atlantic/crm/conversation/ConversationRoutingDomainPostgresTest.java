package com.atlantic.crm.conversation;

import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.identity.IdentityPorts.Audit;
import com.atlantic.crm.identity.IdentityPorts.Event;
import com.atlantic.crm.routing.*;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.conversation.ConversationModel.*;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

@Testcontainers
class ConversationRoutingDomainPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("routing_domain_test");
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static final UUID TEAM=UUID.randomUUID(),OTHER=UUID.randomUUID(),MASTER=UUID.randomUUID(),SUP=UUID.randomUUID(),
        ROLE_MASTER=UUID.randomUUID(),ROLE_SELLER=UUID.randomUUID(),ROLE_SUP=UUID.randomUUID(),
        A=UUID.fromString("00000000-0000-4000-8000-000000000001"),B=UUID.fromString("00000000-0000-4000-8000-000000000002");
    static final Instant NOW=Instant.parse("2026-11-30T13:00:00Z");
    final AtomicReference<Instant> time=new AtomicReference<>(NOW);
    final AtomicBoolean approved=new AtomicBoolean(true),failAudit=new AtomicBoolean(false),allowSeller=new AtomicBoolean(true);
    final AtomicReference<Principal> principal=new AtomicReference<>(new Principal(MASTER,0));
    final AtomicReference<ConversationRoutingDomain.AlertGrant> alerts=new AtomicReference<>();
    RoutingCoordinator service;

    @BeforeAll static void schema() throws Exception {
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().split("[?]",2)[0].endsWith("/routing_domain_test"))
            throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);
        ConversationTestSchema.create(j);
        j.execute("""
            alter table seller_profiles add column type text not null default 'INTERNAL';
            alter table seller_profiles add column routing_status text not null default 'PARTICIPATING';
            alter table channels add column state text not null default 'ENABLED';
            alter table customers add column owner_user_id uuid references users;
            create table messages(
              id uuid primary key,conversation_id uuid not null references conversations,
              episode_id uuid not null references conversation_episodes,channel_id uuid not null references channels,
              sequence bigint not null,direction text not null,actor_type text not null,actor_id uuid references users,
              status text not null,provider_message_id text,received_at timestamptz,created_at timestamptz not null,accepted_at timestamptz,
              unique(conversation_id,sequence)
            );
            """);
        String fixture=new ClassPathResource("routing/routing-test-schema.sql").getContentAsString(StandardCharsets.US_ASCII);
        fixture=fixture.substring(fixture.indexOf("create table routing_cursors("))
            .replace("references routing_test_conversations(id,episode_id,team_id)","references conversation_episodes(conversation_id,id)")
            .replace("foreign key(conversation_id,episode_id,team_id) references conversation_episodes","foreign key(conversation_id,episode_id) references conversation_episodes")
            .replace("references routing_test_sellers(id)","references users(id)");
        j.execute(fixture);
        j.execute(new ClassPathResource("routing/personal-channel-grants-test-schema.sql").getContentAsString(StandardCharsets.UTF_8));
        j.execute(new ClassPathResource("db/migration/V6__idempotency.sql").getContentAsString(StandardCharsets.UTF_8));
        j.execute("""
            alter table conversation_events alter column actor_id drop not null;
            alter table conversations add unique(id,channel_id);
            alter table messages add unique(channel_id,id);
            alter table messages add column type text not null default 'TEXT',add column text text default 'fixture',
                add column content_ref text,add column command_hash text not null default 'fixture',add column occurred_at timestamptz not null default now(),
                add column delivery_updated_at timestamptz,add column failure_code text;
            create table message_events(id uuid primary key,message_id uuid not null references messages,conversation_id uuid not null,
                channel_id uuid not null,sequence bigint not null,event_type text not null,previous_status text,next_status text not null,
                correlation_id uuid not null,recorded_at timestamptz not null);
            create table audit_events(id uuid primary key,actor_user_id uuid,actor_type text not null,action text not null,target_type text not null,
                target_id uuid,outcome text not null,reason_code text,correlation_id uuid not null,created_at timestamptz not null,metadata jsonb not null);
            """);
        j.execute(new ClassPathResource("routing/technical-worker-test-schema.sql").getContentAsString(StandardCharsets.UTF_8));
        j.execute(new ClassPathResource("message/outbox-test-schema.sql").getContentAsString(StandardCharsets.UTF_8));
        j.execute("alter table customers add column name text; alter table customers add column city text; alter table customers add column uf text; alter table users add column name text; alter table teams add column name text default 'Equipe sintética'; alter table channels add column label text default 'Corporativo sintético'; alter table users alter column name set default 'Atendente sintético'");
    }
    void user(UUID id,UUID role,UUID team){
        j.update("insert into users values (?,'ACTIVE',0,'$argon2id$synthetic')",id);
        j.update("insert into user_roles values (?,?,null)",id,role);
        j.update("insert into team_members values (?,?,null)",team,id);
    }
    void cap(UUID role,String code){
        UUID id=j.query("select id from permissions where code=?",(r,n)->r.getObject(1,UUID.class),code).stream().findFirst().orElseGet(()->{
            UUID value=UUID.randomUUID();j.update("insert into permissions values (?,?)",value,code);return value;});
        j.update("insert into role_permissions values (?,?,null)",role,id);
    }
    @BeforeEach void seed(){
        j.execute("truncate attendance_personal_grant_history,routing_worker_teams,routing_worker_grants,message_outbox_events,message_outbox,message_events,audit_events,attendance_personal_grants,idempotency_records,routing_alerts,routing_attempt_clocks,routing_attempts,routing_cycles,routing_cursors,messages,conversation_events,conversation_episodes,conversations,conversation_test_audit,channel_identities,channel_teams,channels,customers,team_members,seller_profiles,role_permissions,permissions,user_roles,roles,teams,users");
        j.update("insert into teams values (?,true),(?,true)",TEAM,OTHER);
        j.update("insert into roles values (?,'MASTER',true),(?,'SELLER_INTERNAL',true),(?,'SUPERVISOR',true)",ROLE_MASTER,ROLE_SELLER,ROLE_SUP);
        user(MASTER,ROLE_MASTER,TEAM);user(SUP,ROLE_SUP,TEAM);user(A,ROLE_SELLER,TEAM);user(B,ROLE_SELLER,TEAM);
        j.update("insert into seller_profiles(user_id,active) values (?,true),(?,true)",A,B);
        cap(ROLE_MASTER,"conversation.assign");cap(ROLE_MASTER,"alert.resolve");cap(ROLE_SUP,"alert.resolve");cap(ROLE_SELLER,"conversation.claim");cap(ROLE_SELLER,"routing.participate");
        var authority=new ConversationRoutingDomain.Authority(){
            public Optional<ConversationRoutingDomain.Grant> operation(Key k,Operation o,Conversation c,ChannelRef ch){
                return approved.get()?Optional.of(grant("conversation.assign")):Optional.empty();
            }
            public Optional<ConversationRoutingDomain.Grant> worker(){return approved.get()?Optional.of(grant("conversation.assign")):Optional.empty();}
            public Optional<ConversationRoutingDomain.AlertGrant> alerts(){return Optional.ofNullable(alerts.get());}
            public boolean sellerAllowed(ConversationRoutingDomain.Grant g,Operation op,Conversation c,ChannelRef ch,UUID seller){return allowSeller.get();}
            public BusinessCalendar calendar(ConversationRoutingDomain.Grant g,UUID team){return new BusinessCalendar(Set.of());}
        };
        var audit=new Audit(){
            public void success(Event e){
                j.update("insert into conversation_test_audit values (?,?,?,?,?,?,?)",e.actorId(),e.action(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId(),"{}");
                if(failAudit.get())throw new IllegalStateException("synthetic audit failure");
            }
            public void deniedOrFailed(Event e){}
        };
        var clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return time.get();}};
        service=new RoutingCoordinator(new JdbcRoutingStore(j),new ConversationRoutingDomain(j,authority,audit),clock,manager);
    }
    ConversationRoutingDomain.Grant grant(String cap){return new ConversationRoutingDomain.Grant(principal.get(),cap);}
    Key conversation(UUID portfolio){return conversation(portfolio,UUID.randomUUID());}
    Key conversation(UUID portfolio,UUID id){
        UUID episode=UUID.randomUUID(),channel=UUID.randomUUID(),identity=UUID.randomUUID();
        UUID contact=portfolio==null?null:UUID.randomUUID();
        new TransactionTemplate(manager).executeWithoutResult(s->{
            j.update("insert into channels(id,kind,mode) values (?,'WHATSAPP_OFFICIAL','FAKE')",channel);
            j.update("insert into channel_teams values (?,?)",channel,TEAM);
            if(contact!=null)j.update("insert into customers(id,team_id,active,owner_user_id) values (?,?,true,?)",contact,TEAM,portfolio);
            j.update("insert into channel_identities values (?,?,?,?)",identity,channel,contact,"fake-"+identity);
            var t=Timestamp.from(NOW.minusSeconds(600));
            j.update("""
                insert into conversations(id,channel_id,channel_identity_id,contact_id,team_id,state,version,episode_id,created_at,updated_at,last_activity_at,waiting_since)
                values (?,?,?,?,?,'WAITING',0,?,?,?,?,?)
                """,id,channel,identity,contact,TEAM,episode,t,t,t,t);
            j.update("insert into conversation_episodes(id,conversation_id,opened_at,first_inbound_at,waiting_since) values (?,?,?,?,?)",episode,id,t,t,t);
            j.update("insert into messages(id,conversation_id,episode_id,channel_id,sequence,direction,actor_type,status,provider_message_id,received_at,created_at) values (?,?,?,?,1,'INBOUND','CONTACT','RECEIVED','fake-in',?,?)",UUID.randomUUID(),id,episode,channel,t,t);
        });
        return new Key(id,episode,TEAM);
    }
    void outbound(Key k,String actor,String status,boolean accepted){
        UUID ch=j.queryForObject("select channel_id from conversations where id=?",UUID.class,k.conversationId());
        long seq=j.queryForObject("select max(sequence)+1 from messages where conversation_id=?",Long.class,k.conversationId());
        var at=Timestamp.from(time.get());
        j.update("insert into messages(id,conversation_id,episode_id,channel_id,sequence,direction,actor_type,actor_id,status,provider_message_id,created_at,accepted_at) values (?,?,?,?,?,'OUTBOUND',?,?,?,?,?,?)",
            UUID.randomUUID(),k.conversationId(),k.episodeId(),ch,seq,actor,"HUMAN".equals(actor)?A:null,status,accepted?"fake-out-"+seq:null,at,accepted?at:null);
    }
    long count(String sql){return j.queryForObject(sql,Long.class);}
    UUID assignee(Key k){return j.queryForObject("select assignee_id from conversations where id=?",UUID.class,k.conversationId());}
    private final ThreadLocal<Principal> claimPrincipal=new ThreadLocal<>();
    private AttendanceManualClaimService claims(){
        var sessions=new com.atlantic.crm.identity.IdentityPorts.Sessions(){
            public Principal current(){return claimPrincipal.get();}
            public void revokeAll(UUID user,String reason,Instant now){throw new UnsupportedOperationException();}
        };
        var audit=new Audit(){
            private void append(Event e){j.update("insert into conversation_test_audit values (?,?,?,?,?,?,?)",e.actorId(),e.action(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId(),"{}");}
            public void success(Event e){append(e);if(failAudit.get())throw new IllegalStateException("synthetic audit failure");}
            public void deniedOrFailed(Event e){assertNull(e.targetId());assertTrue(e.protectedMetadata().isEmpty());append(e);}
        };
        var clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return time.get();}};
        return new AttendanceManualClaimService(j,new JdbcPersonalChannelGrants(j),sessions,audit,clock,
            tools.jackson.databind.json.JsonMapper.builder().build(),manager);
    }
    private void claimCapabilities(){
        for(UUID role:List.of(ROLE_MASTER,ROLE_SELLER,ROLE_SUP)){
            for(String cap:List.of("channel.read","channel.personal.access","conversation.read","message.read","attachment.read"))cap(role,cap);
        }
        cap(ROLE_SUP,"conversation.claim");cap(ROLE_MASTER,"conversation.claim"); // deliberately excessive persisted grant, ceiling denies
        for(UUID role:List.of(ROLE_MASTER,ROLE_SELLER,ROLE_SUP))cap(role,"customer.read");
    }
    private com.atlantic.crm.identity.IdentityPorts.Receipt claimAs(AttendanceManualClaimService service,UUID actor,Key k,long v,String key){
        claimPrincipal.set(new Principal(actor,0));
        try{return service.claim(k.conversationId(),v,key);}finally{claimPrincipal.remove();}
    }
    private int failure(Runnable action){
        return assertThrows(com.atlantic.crm.identity.IdentityException.class,action::run).status();
    }
    private Conversation conversationState(Key k){
        return new TransactionTemplate(manager).execute(t->new ConversationRepository(j).get(k.conversationId(),true).orElseThrow());
    }
    private AttendanceReadServices reads(){
        var sessions=new com.atlantic.crm.identity.IdentityPorts.Sessions(){public Principal current(){return claimPrincipal.get();}public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}};
        var audit=new Audit(){public void success(Event e){}public void deniedOrFailed(Event e){}};
        var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){public void put(UUID id,byte[] b){throw new AssertionError();}public Optional<byte[]> get(UUID id,long max){throw new AssertionError();}};
        return AttendanceReadServices.approved(j,new JdbcPersonalChannelGrants(j),sessions,audit,new com.atlantic.crm.identity.IdentityCursor(new byte[32]),storage,
            Clock.fixed(NOW,ZoneOffset.UTC),tools.jackson.databind.json.JsonMapper.builder().build(),manager);
    }
    private UUID personal(Key k,UUID owner){
        UUID channel=conversationState(k).channelId();
        j.update("update channels set kind='WHATSAPP_PERSONAL',owner_user_id=? where id=?",owner,channel);
        return channel;
    }
    private UUID grantPersonal(UUID grantee,UUID channel,UUID owner){
        UUID grant=UUID.randomUUID();
        new TransactionTemplate(manager).executeWithoutResult(t->{
            j.queryForList("select id from roles where code='MASTER' and active for update",UUID.class);
            j.update("insert into attendance_personal_grants values (?,?,?,?,?,null)",grant,grantee,channel,owner,Timestamp.from(NOW));
        });
        return grant;
    }
    private void revokePersonal(UUID grant){
        new TransactionTemplate(manager).executeWithoutResult(t->{
            j.queryForList("select id from roles where code='MASTER' and active for update",UUID.class);
            j.update("update attendance_personal_grants set revoked_at=? where id=?",Timestamp.from(NOW.plusSeconds(1)),grant);
        });
    }
    private Clock workerClock(){return new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return time.get();}};}
    private tools.jackson.databind.json.JsonMapper workerJson(){return tools.jackson.databind.json.JsonMapper.builder().build();}
    private Audit messageAudit(){return new com.atlantic.crm.shared.JdbcIdentityAudit(j,workerJson());}
    private RoutingTechnicalTransaction technicalWorker(){
        var access=new RoutingTechnicalAccess(new JdbcRoutingTechnicalAuthority(j));
        return RoutingTechnicalTransaction.forConversationDomain(j,access,new JdbcPersonalChannelGrants(j),
            team->new BusinessCalendar(Set.of()),new JdbcRoutingTechnicalAudit(j,workerJson()),workerClock(),manager);
    }
    private void enableTechnical(){
        j.update("insert into routing_worker_grants values ('routing-worker',0,true,true,true)");
        j.update("insert into routing_worker_teams values ('routing-worker',?,null)",TEAM);
    }
    private com.atlantic.crm.message.FakeMessageOutbox outbox(com.atlantic.crm.channel.FakeCommunicationAdapter adapter){
        var sessions=new com.atlantic.crm.identity.IdentityPorts.Sessions(){
            public Principal current(){return claimPrincipal.get();}
            public void revokeAll(UUID u,String r,Instant n){throw new UnsupportedOperationException();}
        };
        return new com.atlantic.crm.message.FakeMessageOutbox(j,new JdbcPersonalChannelGrants(j),sessions,messageAudit(),
            (p,c,ch)->true,()->Optional.of(new com.atlantic.crm.message.FakeMessageOutbox.WorkerGrant("message-outbox-worker",0,true,Set.of(TEAM))),
            new AcceptedHumanResponse(j,messageAudit(),workerClock()),adapter,workerClock(),workerJson(),manager);
    }
    private UUID enqueue(com.atlantic.crm.message.FakeMessageOutbox out,Key k,UUID actor,String key){
        claimPrincipal.set(new Principal(actor,0));
        try{return workerJson().readValue(out.enqueue(k.conversationId(),k.episodeId(),"fixture response",key).json(),
            com.atlantic.crm.message.FakeMessageOutbox.Queued.class).messageId();}finally{claimPrincipal.remove();}
    }
    private void sendCapabilities(){claimCapabilities();cap(ROLE_SELLER,"message.send");cap(ROLE_SUP,"message.send");}
    @Test void technicalWorkerProcessesScopedDueWithRealDomainAndNoHumanSession(){
        claimCapabilities();enableTechnical();var k=conversation(null);assertEquals(Outcome.ASSIGNED,service.automatic(k).outcome());
        var other=conversation(null);j.update("update conversations set team_id=? where id=?",OTHER,other.conversationId());
        j.update("insert into routing_cycles values (?,?,?,'WAITING',0,null,?)",other.conversationId(),other.episodeId(),OTHER,Timestamp.from(NOW));
        principal.set(null);time.set(NOW.plusSeconds(300));
        var worker=technicalWorker();var batch=worker.scan(10,null);assertEquals(1,batch.items().size());var due=batch.items().getFirst();
        assertEquals(k,due.key());assertEquals(Outcome.EXPIRED,worker.process(due,batch.grantVersion()).outcome());
        assertEquals(Outcome.NOT_DUE,worker.process(due,batch.grantVersion()).outcome());
        assertNull(assignee(k));assertEquals(1,count("select count(*) from routing_attempts where state='EXPIRED'"));
        assertEquals(1,count("select count(*) from audit_events where actor_type='TECHNICAL' and actor_user_id is null"));
        assertEquals(1,count("select count(*) from conversation_events where event_type='assignment.expired' and actor_id is null"));
        var next=worker.scan(10,null).items().getFirst();
        assertEquals(Outcome.ASSIGNED,worker.process(next,0).outcome());assertEquals(B,assignee(k));
        j.update("update routing_worker_grants set version=1,active=false where identity_code='routing-worker'");
        assertEquals(403,failure(()->worker.scan(10,null)));assertEquals(403,failure(()->worker.process(next,0)));
    }
    @Test void technicalWorkerAuditRollbackAndTeamGrantRevocation(){
        claimCapabilities();enableTechnical();var k=conversation(null);service.automatic(k);
        time.set(NOW.plusSeconds(300));principal.set(null);var access=new RoutingTechnicalAccess(new JdbcRoutingTechnicalAuthority(j));
        var worker=RoutingTechnicalTransaction.forConversationDomain(j,access,new JdbcPersonalChannelGrants(j),
            team->new BusinessCalendar(Set.of()),e->{new JdbcRoutingTechnicalAudit(j,workerJson()).append(e);throw new IllegalStateException("synthetic rollback");},workerClock(),manager);
        var due=worker.scan(1,null).items().getFirst();
        assertThrows(IllegalStateException.class,()->worker.process(due,0));
        assertEquals(A,assignee(k));assertEquals(1,count("select count(*) from routing_attempts where state='OFFERED'"));
        assertEquals(0,count("select count(*) from audit_events"));
        j.update("update routing_worker_teams set revoked_at=? where identity_code='routing-worker' and team_id=?",Timestamp.from(time.get()),TEAM);
        j.update("update routing_worker_grants set version=1 where identity_code='routing-worker'");
        assertEquals(403,failure(()->worker.process(due,0)));
    }
    @Test void firstHumanResponseFromActualOutboxOnlyAfterAcceptanceAndOnce(){
        sendCapabilities();var k=conversation(null);assertEquals(A,service.automatic(k).sellerId());
        assertEquals(200,claimAs(claims(),A,k,1,"claim-first").status());
        assertNull(conversationState(k).firstHumanResponseAt());
        time.set(NOW.plusSeconds(60));outbound(k,"AI","SENT",true);
        var adapter=new com.atlantic.crm.channel.FakeCommunicationAdapter(workerClock(),Map.of());var out=outbox(adapter);
        UUID id=enqueue(out,k,A,"first");
        assertNull(conversationState(k).firstHumanResponseAt());
        assertEquals(1,count("select count(*) from routing_attempts where state='OFFERED'"));
        assertEquals("DONE",out.processNext().orElseThrow().state());
        assertEquals(time.get(),conversationState(k).firstHumanResponseAt());
        assertEquals(1,count("select count(*) from routing_attempts where state='ANSWERED'"));
        assertEquals(1,count("select count(*) from conversation_events where event_type='routing.first_human_response'"));
        assertEquals(id,enqueue(out,k,A,"first"));
        assertTrue(out.processNext().isEmpty());assertTrue(out.reconcile(id).isEmpty());
        time.set(NOW.plusSeconds(120));enqueue(out,k,A,"second");out.processNext();
        assertEquals(NOW.plusSeconds(60),conversationState(k).firstHumanResponseAt());
        assertEquals(1,count("select count(*) from conversation_events where event_type='routing.first_human_response'"));
    }
    @Test void acceptedResponseAndTechnicalExpiryRaceAreConsistent()throws Exception{
        sendCapabilities();enableTechnical();var k=conversation(null);service.automatic(k);
        assertEquals(200,claimAs(claims(),A,k,1,"race-claim").status());
        time.set(NOW.plusSeconds(299));
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        Clock transport=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}
            public Instant instant(){entered.countDown();try{if(!release.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("fixture timeout");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return time.get();}};
        var adapter=new com.atlantic.crm.channel.FakeCommunicationAdapter(transport,Map.of());var out=outbox(adapter);
        enqueue(out,k,A,"race-msg");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{
            var sending=pool.submit(()->out.processNext());assertTrue(entered.await(20,java.util.concurrent.TimeUnit.SECONDS));
            time.set(NOW.plusSeconds(300));principal.set(null);var worker=technicalWorker();var due=worker.scan(10,null).items().getFirst();
            var expiry=pool.submit(()->worker.process(due,0));release.countDown();
            var result=expiry.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals("DONE",sending.get(20,java.util.concurrent.TimeUnit.SECONDS).orElseThrow().state());
            assertTrue(Set.of(Outcome.EXPIRED,Outcome.NOT_DUE).contains(result.outcome()));
            assertEquals(NOW.plusSeconds(300),conversationState(k).firstHumanResponseAt());
            assertEquals("ANSWERED",j.queryForObject("select state from routing_cycles",String.class));
            long expired=count("select count(*) from routing_attempts where state='EXPIRED'");
            assertEquals(result.outcome()==Outcome.EXPIRED?1L:0L,expired);
            assertEquals(expired,count("select expired from routing_cycles"));
            assertEquals(1,count("select count(*) from conversation_events where event_type='routing.first_human_response'"));
            assertEquals(0,count("select count(*) from routing_attempts where state='OFFERED'"));
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void acceptedResponseAfterThreeTechnicalExpiriesRetainsEscalation(){
        sendCapabilities();enableTechnical();var k=conversation(null);service.automatic(k);principal.set(null);
        var worker=technicalWorker();
        for(int i=1;i<=3;i++){
            time.set(NOW.plusSeconds(i*300L));var due=worker.scan(10,null).items().getFirst();
            assertEquals(i==3?Outcome.ESCALATED:Outcome.EXPIRED,worker.process(due,0).outcome());
            if(i<3){var next=worker.scan(10,null).items().getFirst();assertEquals(Outcome.ASSIGNED,worker.process(next,0).outcome());}
        }
        assertEquals(200,claimAs(claims(),SUP,k,6,"escalated-claim").status());
        var out=outbox(new com.atlantic.crm.channel.FakeCommunicationAdapter(workerClock(),Map.of()));enqueue(out,k,SUP,"after-escalation");
        assertEquals("DONE",out.processNext().orElseThrow().state());
        assertEquals(time.get(),conversationState(k).firstHumanResponseAt());
        assertEquals(3,count("select count(*) from routing_attempts where state='EXPIRED'"));
        assertEquals(1,count("select count(*) from routing_alerts"));
        assertEquals("ESCALATED",j.queryForObject("select state from routing_cycles",String.class));
    }
    @Test void oldEpisodeAcceptedConfirmationDoesNotFinishCurrentAttempt()throws Exception{
        sendCapabilities();var old=conversation(null);service.automatic(old);
        assertEquals(200,claimAs(claims(),A,old,1,"old-claim").status());
        time.set(NOW.plusSeconds(60));
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        Clock transport=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}
            public Instant instant(){entered.countDown();try{if(!release.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("fixture timeout");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return time.get();}};
        var adapter=new com.atlantic.crm.channel.FakeCommunicationAdapter(transport,Map.of());var out=outbox(adapter);
        enqueue(out,old,A,"old-message");
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try{
            var sending=pool.submit(()->out.processNext());assertTrue(entered.await(20,java.util.concurrent.TimeUnit.SECONDS));
            UUID ep=UUID.randomUUID();var current=new Key(old.conversationId(),ep,TEAM);
            new TransactionTemplate(manager).executeWithoutResult(t->{
                j.queryForList("select id from roles where code='MASTER' and active for update",UUID.class);
                var at=Timestamp.from(time.get());
                j.update("update routing_attempts set state='CANCELLED',finished_at=? where conversation_id=? and episode_id=?",at,old.conversationId(),old.episodeId());
                j.update("update routing_cycles set state='CANCELLED',next_check_at=null where conversation_id=? and episode_id=?",old.conversationId(),old.episodeId());
                j.update("update conversation_episodes set closed_at=? where id=?",at,old.episodeId());
                j.update("insert into conversation_episodes(id,conversation_id,opened_at,first_inbound_at,waiting_since) values (?,?,?,?,?)",ep,old.conversationId(),at,at,at);
                j.update("update conversations set episode_id=?,state='WAITING',assignee_id=null,version=version+1,waiting_since=?,updated_at=? where id=?",ep,at,at,old.conversationId());
                UUID channel=conversationState(current).channelId();
                j.update("insert into messages(id,conversation_id,episode_id,channel_id,sequence,direction,actor_type,status,provider_message_id,received_at,created_at) values (?,?,?,?,3,'INBOUND','CONTACT','RECEIVED','fake-new',?,?)",UUID.randomUUID(),old.conversationId(),ep,channel,at,at);
            });
            assertEquals(Outcome.ASSIGNED,service.automatic(current).outcome());
            release.countDown();assertEquals("DONE",sending.get(20,java.util.concurrent.TimeUnit.SECONDS).orElseThrow().state());
            assertNull(conversationState(current).firstHumanResponseAt());
            assertEquals(1,count("select count(*) from routing_attempts where state='OFFERED'"));
            assertEquals(0,count("select count(*) from conversation_events where event_type='routing.first_human_response'"));
        }finally{release.countDown();pool.shutdownNow();}
    }

    @Test void personalGrantNeverReactivatesOnOwnerReturnAndRegrantInvalidatesOldCursor(){
        claimCapabilities();var k=conversation(null);conversation(null);UUID ch=personal(k,A);UUID grant=grantPersonal(MASTER,ch,A);
        var read=reads();claimPrincipal.set(new Principal(MASTER,0));var first=read.list(new Filter(null,null,null,null,null,null,1,null));
        assertNotNull(first.nextCursor());assertEquals(k.conversationId(),read.detail(k.conversationId()).conversation().id());
        j.update("update channels set owner_user_id=? where id=?",B,ch);
        j.update("update channels set owner_user_id=? where id=?",A,ch);
        assertEquals(404,failure(()->read.detail(k.conversationId())));
        assertEquals(1,count("select count(*) from attendance_personal_grants where revoked_at is not null"));
        assertThrows(org.springframework.dao.DataAccessException.class,()->j.update("update attendance_personal_grants set revoked_at=null where id=?",grant));
        grantPersonal(MASTER,ch,A);
        assertEquals(k.conversationId(),read.detail(k.conversationId()).conversation().id());
        assertEquals(400,failure(()->read.list(new Filter(null,null,null,null,null,null,1,first.nextCursor()))));
        assertEquals(3,count("select count(*) from attendance_personal_grant_history"));claimPrincipal.remove();
    }

    @Test void manualClaimPreservesOfferDeadlineAndRevalidatesReceipt(){
        claimCapabilities();var k=conversation(A);var claims=claims();var read=reads();
        assertEquals(Outcome.ASSIGNED,service.automatic(k).outcome());assertEquals(A,assignee(k));
        claimPrincipal.set(new Principal(A,0));
        var before=read.routing(k.conversationId()).orElseThrow();assertEquals(NOW.plusSeconds(300),before.deadlineAt());
        var access=AttendanceReadAccess.approved(j,new JdbcPersonalChannelGrants(j));
        assertFalse(new TransactionTemplate(manager).<Boolean>execute(t->access.readContent(claimPrincipal.get(),conversationState(k))));
        var receipt=claimAs(claims,A,k,1,"same");
        assertEquals(200,receipt.status());assertEquals(State.IN_PROGRESS,conversationState(k).state());
        assertEquals(receipt,claimAs(claims,A,k,1,"same"));
        claimPrincipal.set(new Principal(A,0));
        assertTrue(new TransactionTemplate(manager).<Boolean>execute(t->access.readContent(claimPrincipal.get(),conversationState(k))));
        assertEquals(before,read.routing(k.conversationId()).orElseThrow());
        assertEquals(1,count("select count(*) from routing_attempts where state='OFFERED'"));
        assertEquals(1,count("select count(*) from conversation_events where event_type='conversation.claimed'"));
        assertEquals(1,count("select count(*) from idempotency_records"));
        assertEquals(409,failure(()->claimAs(claims,A,k,2,"same")));
        j.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='conversation.claim')",Timestamp.from(NOW),ROLE_SELLER);
        assertEquals(403,failure(()->claimAs(claims,A,k,1,"same")));
        assertEquals(1,count("select count(*) from idempotency_records"));claimPrincipal.remove();
    }
    @Test void directManualAcceptSupervisorExternalAndMasterCeiling(){
        claimCapabilities();var claims=claims();
        var masterTarget=conversation(null);
        assertEquals(403,failure(()->claimAs(claims,MASTER,masterTarget,0,"master")));
        var supTarget=conversation(null);
        j.update("insert into routing_cycles values (?,?,?,'WAITING',0,null,?)",supTarget.conversationId(),supTarget.episodeId(),TEAM,Timestamp.from(NOW));
        assertEquals(200,claimAs(claims,SUP,supTarget,0,"sup").status());
        assertEquals(SUP,assignee(supTarget));
        assertEquals("CANCELLED",j.queryForObject("select state from routing_cycles where conversation_id=?",String.class,supTarget.conversationId()));
        UUID external=UUID.randomUUID(),role=UUID.randomUUID();
        j.update("insert into roles values (?,'SELLER_EXTERNAL',true)",role);user(external,role,TEAM);
        j.update("insert into seller_profiles(user_id,active,type,routing_status) values (?,true,'EXTERNAL','PAUSED')",external);
        for(String cap:List.of("channel.read","conversation.read","conversation.claim","message.read","attachment.read"))cap(role,cap);
        var externalTarget=conversation(null);assertEquals(200,claimAs(claims,external,externalTarget,0,"external").status());
        assertEquals(external,assignee(externalTarget));assertEquals(0,count("select count(*) from routing_attempts"));
        assertNotEquals(Outcome.ASSIGNED,service.automatic(externalTarget).outcome());
        assertEquals(0,count("select count(*) from routing_attempts"));
        var foreign=conversation(null);
        j.update("update team_members set left_at=? where user_id=?",Timestamp.from(NOW),external);
        j.update("insert into team_members values (?,?,null)",OTHER,external);
        assertEquals(404,failure(()->claimAs(claims,external,foreign,0,"foreign")));
    }
    @Test void manualClaimAndAutomaticShareLocksAndOnlyOneWinner()throws Exception{
        claimCapabilities();var claims=claims();var k=conversation(null);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{
            var gate=new java.util.concurrent.CyclicBarrier(2);
            var a=pool.submit(()->{gate.await(10,java.util.concurrent.TimeUnit.SECONDS);try{return claimAs(claims,A,k,0,"a").status();}catch(com.atlantic.crm.identity.IdentityException e){return e.status();}});
            var b=pool.submit(()->{gate.await(10,java.util.concurrent.TimeUnit.SECONDS);try{return claimAs(claims,B,k,0,"b").status();}catch(com.atlantic.crm.identity.IdentityException e){return e.status();}});
            int x=a.get(20,java.util.concurrent.TimeUnit.SECONDS),y=b.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1,java.util.stream.IntStream.of(x,y).filter(v->v==200).count());
            assertTrue(x==200||x==404||x==409);assertTrue(y==200||y==404||y==409);
            assertEquals(1,count("select count(*) from idempotency_records"));
            var k2=conversation(null);var gate2=new java.util.concurrent.CyclicBarrier(2);
            var manual=pool.submit(()->{gate2.await(10,java.util.concurrent.TimeUnit.SECONDS);try{return claimAs(claims,SUP,k2,0,"race").status();}catch(com.atlantic.crm.identity.IdentityException e){return e.status();}});
            var auto=pool.submit(()->{gate2.await(10,java.util.concurrent.TimeUnit.SECONDS);return service.automatic(k2).outcome();});
            int m=manual.get(20,java.util.concurrent.TimeUnit.SECONDS);var d=auto.get(20,java.util.concurrent.TimeUnit.SECONDS);
            if(m==200){assertNotEquals(Outcome.ASSIGNED,d);assertEquals(SUP,assignee(k2));assertEquals(0,count("select count(*) from routing_attempts"));}
            else{assertEquals(409,m);assertEquals(Outcome.ASSIGNED,d);assertEquals(State.WAITING,conversationState(k2).state());assertEquals(1,count("select count(*) from routing_attempts"));}
            assertEquals(1,conversationState(k2).version());
        }finally{pool.shutdownNow();}
    }
    @Test void manualClaimRollsBackCycleReceiptEventAndAudit(){
        claimCapabilities();var claims=claims();var k=conversation(null);
        j.update("insert into routing_cycles values (?,?,?,'WAITING',0,null,?)",k.conversationId(),k.episodeId(),TEAM,Timestamp.from(NOW));
        failAudit.set(true);
        assertEquals(503,failure(()->claimAs(claims,SUP,k,0,"rollback")));
        assertEquals(State.WAITING,conversationState(k).state());assertNull(assignee(k));
        assertEquals("WAITING",j.queryForObject("select state from routing_cycles",String.class));
        assertEquals(0,count("select count(*) from idempotency_records"));
        assertEquals(0,count("select count(*) from conversation_events"));
        assertEquals(0,count("select count(*) from conversation_test_audit where outcome='SUCCESS'"));
        failAudit.set(false);assertEquals(200,claimAs(claims,SUP,k,0,"rollback").status());
        assertEquals(1,count("select count(*) from conversation_test_audit where outcome='SUCCESS'"));
    }
    @Test void expiredOfferCannotBeAcceptedAndEscalationHistorySurvivesDirectClaim(){
        claimCapabilities();var claims=claims();var k=conversation(null);service.automatic(k);time.set(NOW.plusSeconds(300));
        assertEquals(409,failure(()->claimAs(claims,A,k,1,"expired")));
        assertEquals(State.WAITING,conversationState(k).state());
        assertEquals(1,count("select count(*) from routing_attempts where state='OFFERED'"));
        // Seed a terminal escalation as a historical fixture, without invoking a human as worker.
        var escalated=conversation(null);j.update("update conversations set state='ESCALATED' where id=?",escalated.conversationId());
        j.update("insert into routing_cycles values (?,?,?,'ESCALATED',3,null,null)",escalated.conversationId(),escalated.episodeId(),TEAM);
        j.update("insert into routing_alerts values (?,?,?,?)",escalated.conversationId(),escalated.episodeId(),TEAM,Timestamp.from(NOW));
        assertEquals(200,claimAs(claims,SUP,escalated,0,"escalated").status());
        claimPrincipal.set(new Principal(SUP,0));
        var info=reads().routing(escalated.conversationId()).orElseThrow();
        assertEquals(CycleState.ESCALATED,info.state());assertEquals(3,info.expiredAttempts());assertEquals(NOW,info.escalatedAt());
        assertEquals(1,count("select count(*) from routing_alerts"));assertEquals(1,count("select count(*) from routing_attempts"));
        claimPrincipal.remove();
    }
    @Test void persistedPersonalGrantsIsolateChannelOwnerRevocationAndCursor(){
        claimCapabilities();var claims=claims();var read=reads();
        var one=conversation(null);var two=conversation(null);var corporate=conversation(null);
        UUID ch1=personal(one,A),ch2=personal(two,A);
        claimPrincipal.set(new Principal(MASTER,0));
        assertEquals(404,failure(()->read.detail(one.conversationId())));
        UUID g=grantPersonal(MASTER,ch1,A);
        assertEquals(one.conversationId(),read.detail(one.conversationId()).conversation().id());
        assertEquals(404,failure(()->read.detail(two.conversationId())));
        var page=read.list(new Filter(null,null,null,null,null,null,1,null));assertNotNull(page.nextCursor());
        revokePersonal(g);grantPersonal(MASTER,ch2,A);
        assertEquals(400,failure(()->read.list(new Filter(null,null,null,null,null,null,1,page.nextCursor()))));
        assertEquals(404,failure(()->read.detail(one.conversationId())));
        assertEquals(two.conversationId(),read.detail(two.conversationId()).conversation().id());
        j.update("update channels set owner_user_id=? where id=?",B,ch2);
        assertEquals(404,failure(()->read.detail(two.conversationId())));
        assertEquals(corporate.conversationId(),read.detail(corporate.conversationId()).conversation().id());
        claimPrincipal.remove();
        assertEquals(404,failure(()->claimAs(claims,A,one,0,"no-grant")));
        UUID ownerGrant=grantPersonal(A,ch1,A);
        assertEquals(200,claimAs(claims,A,one,0,"owner-claim").status());
        revokePersonal(ownerGrant);
        assertEquals(404,failure(()->claimAs(claims,A,one,0,"owner-claim")));
    }
    @Test void inboxProjectionUsesPersistedDeadlineAndRedactsCustomerUntilAccepted(){
        claimCapabilities();var read=reads();var claims=claims();var k=conversation(A);conversation(B);
        j.update("update customers set name='Cliente sintético',city='Fixture',uf='MG' where id=(select contact_id from conversations where id=?)",k.conversationId());
        claimPrincipal.set(new Principal(A,0));
        var filter=new Filter(null,null,null,null,null,"corporativo",20,null);
        var queued=read.inbox(filter);assertEquals(1,queued.items().size());
        var row=queued.items().getFirst();assertTrue(row.metadataOnly());assertNull(row.customerLabel());assertNull(row.deadlineAt());
        assertEquals("Corporativo sintético",row.channelLabel());assertEquals("Equipe sintética",row.teamLabel());
        assertEquals(Outcome.ASSIGNED,service.automatic(k).outcome());
        var offered=read.inboxDetail(k.conversationId());assertTrue(offered.metadataOnly());assertEquals(NOW.plusSeconds(300),offered.deadlineAt());
        assertEquals(0,offered.expiredAttempts());assertEquals(CycleState.OFFERED,offered.routingState());
        assertEquals(200,claimAs(claims,A,k,1,"projected").status());
        claimPrincipal.set(new Principal(A,0));
        var accepted=read.inboxDetail(k.conversationId());assertFalse(accepted.metadataOnly());assertEquals("Cliente sintético",accepted.customerLabel());
        assertEquals(2,accepted.version());assertEquals(offered.deadlineAt(),accepted.deadlineAt());
        j.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='message.read')",Timestamp.from(NOW),ROLE_SELLER);
        var revoked=read.inboxDetail(k.conversationId());assertTrue(revoked.metadataOnly());assertNull(revoked.customerLabel());
        claimPrincipal.remove();
    }

    @Test void remoteSearchUsesOnlyAuthorizedMetadataAndCustomerName(){
        claimCapabilities();var read=reads();var claims=claims();
        var own=conversation(A);var other=conversation(B);
        j.update("update customers set name='Fazenda sintética',city='Fixture',uf='MG' where id=(select contact_id from conversations where id=?)",own.conversationId());
        j.update("update customers set name='Segredo de outra carteira' where id=(select contact_id from conversations where id=?)",other.conversationId());
        claimPrincipal.set(new Principal(A,0));
        assertTrue(read.list(new Filter(null,null,null,null,null,"fazenda",20,null)).items().isEmpty());
        assertEquals(1,read.list(new Filter(null,null,null,null,null,"WHATSAPP_OFFICIAL",20,null)).items().size());
        assertTrue(read.list(new Filter(null,null,null,null,null,"segredo",20,null)).items().isEmpty());
        claimAs(claims,A,own,0,"accepted");
        claimPrincipal.set(new Principal(A,0));
        assertEquals(1,read.list(new Filter(null,null,null,null,null,"sintetica",20,null)).items().size());
        assertTrue(read.list(new Filter(null,null,null,null,null,"segredo",20,null)).items().isEmpty());
        claimPrincipal.set(new Principal(MASTER,0));
        assertEquals(1,read.list(new Filter(null,null,null,null,null,"segredo",20,null)).items().size());
        claimPrincipal.remove();
    }

    @Test void administrativeCalendarRecalculatesActiveAttemptAndRollsBackOnLaterInvalidCycle(){
        cap(ROLE_MASTER,"routing.calendar.manage");
        time.set(Instant.parse("2026-11-30T12:58:00Z"));
        var k=conversation(null,UUID.fromString("00000000-0000-4000-8000-000000000011"));assertEquals(Outcome.ASSIGNED,service.automatic(k).outcome());
        time.set(NOW);
        var ds=j.getDataSource();var sessions=org.mockito.Mockito.mock(com.atlantic.crm.identity.IdentityPorts.Sessions.class);
        org.mockito.Mockito.when(sessions.current()).thenReturn(new Principal(MASTER,0));
        var access=new com.atlantic.crm.security.CommercialAccess(j,sessions);
        j.execute("create table if not exists routing_calendar_settings(singleton boolean primary key,version bigint not null,holidays text not null); truncate routing_calendar_settings; insert into routing_calendar_settings values(true,0,'')");
        var audit=org.mockito.Mockito.mock(Audit.class);
        var json=tools.jackson.databind.json.JsonMapper.builder().build();
        var receipts=org.mockito.Mockito.mock(com.atlantic.crm.identity.IdentityPorts.Idempotency.class);
        org.mockito.Mockito.when(receipts.execute(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any())).thenAnswer(inv->((java.util.function.Supplier<?>)inv.getArgument(3)).get());
        var admin=new RoutingAdminService(j,access,sessions,audit,receipts,Clock.fixed(NOW,ZoneOffset.UTC),manager,json);
        var date=LocalDate.of(2026,11,30);
        var invalid=conversation(null,UUID.fromString("ffffffff-ffff-4fff-8fff-ffffffffffff"));j.update("update channels set mode='REAL' where id=(select channel_id from conversations where id=?)",invalid.conversationId());
        j.update("insert into routing_cycles values(?,?,?,'WAITING',0,null,?)",invalid.conversationId(),invalid.episodeId(),invalid.teamId(),Timestamp.from(NOW));
        var original=j.queryForObject("select deadline from routing_attempts where conversation_id=?",Timestamp.class,k.conversationId());
        assertThrows(com.atlantic.crm.identity.IdentityException.class,()->admin.change(new RoutingAdminService.Change(0,List.of(date)),"blocked"));
        assertEquals(original,j.queryForObject("select deadline from routing_attempts where conversation_id=?",Timestamp.class,k.conversationId()));
        assertEquals(0,admin.calendar().version());assertEquals(300000000L,count("select remaining_micros from routing_attempt_clocks"));
        j.update("delete from routing_cycles where conversation_id=?",invalid.conversationId());
        assertEquals(200,admin.change(new RoutingAdminService.Change(0,List.of(date)),"ok").status());
        assertEquals(1,admin.calendar().version());assertEquals(180000000L,count("select remaining_micros from routing_attempt_clocks"));
        assertEquals(Instant.parse("2026-12-01T11:03:00Z"),j.queryForObject("select deadline from routing_attempts where conversation_id=?",Timestamp.class,k.conversationId()).toInstant());
    }
    @Test void actualRepositoryUpdatesConversationAndAuditAtomically(){
        var k=conversation(B);assertEquals(B,service.automatic(k).sellerId());assertEquals(B,assignee(k));
        assertEquals(1,count("select count(*) from conversation_events where event_type='assignment.offered'"));
        assertEquals(1,count("select count(*) from conversation_test_audit where outcome='SUCCESS'"));
        assertEquals(1,count("select count(*) from conversations where version=1"));
    }
    @Test void persistedGrantAndCurrentAuthzVersionAreRequired(){
        var k=conversation(null);principal.set(new Principal(MASTER,99));
        assertEquals(Outcome.BLOCKED,service.automatic(k).outcome());
        principal.set(new Principal(MASTER,0));j.update("delete from role_permissions where role_id=?",ROLE_MASTER);
        assertEquals(Outcome.BLOCKED,service.automatic(k).outcome());assertNull(assignee(k));
    }
    @Test void automaticRoutingRequiresPersistedParticipation(){
        j.update("update role_permissions set revoked_at=? where role_id=? and permission_id=(select id from permissions where code='routing.participate')",Timestamp.from(NOW),ROLE_SELLER);
        assertEquals(Outcome.NO_COVERAGE,service.automatic(conversation(null)).outcome());
        assertEquals(0,count("select count(*) from routing_attempts"));
    }
    @Test void actualEligibilityUsesMembershipRolePauseAndExplicitPolicy(){
        var k=conversation(A);j.update("insert into team_members values (?,?,null)",OTHER,A);
        assertEquals(B,service.automatic(k).sellerId());
        var k2=conversation(null);j.update("update seller_profiles set routing_status='PAUSED' where user_id=?",B);
        assertEquals(Outcome.NO_COVERAGE,service.automatic(k2).outcome());
        allowSeller.set(false);assertEquals(Outcome.NO_COVERAGE,service.automatic(conversation(null)).outcome());
    }
    @Test void onlyPersistedAcceptedHumanReplyStopsRouting(){
        var k=conversation(null);assertEquals(A,service.automatic(k).sellerId());
        time.set(NOW.plusSeconds(60));outbound(k,"AI","SENT",true);outbound(k,"HUMAN","QUEUED",false);
        assertEquals(Outcome.NOT_DUE,service.recordHumanResponse(k).outcome());
        outbound(k,"HUMAN","SENT",true);
        assertEquals(Outcome.ANSWERED,service.recordHumanResponse(k).outcome());
        assertEquals(1,count("select count(*) from routing_cycles where state='ANSWERED' and first_response_at is not null"));
        assertEquals(1,count("select count(*) from conversations where first_human_response_at is not null and waiting_since is not null"));
        assertEquals(1,count("select count(*) from conversation_episodes where first_human_response_at is not null"));
        assertEquals(1,count("select count(*) from conversation_events where event_type='routing.first_human_response'"));
        assertEquals(Outcome.ALREADY_TERMINAL,service.recordHumanResponse(k).outcome());
        assertEquals(0,count("select count(*) from routing_attempts where state='EXPIRED'"));
    }
    @Test void responseAndCycleRollbackTogetherIfAuditFails(){
        var k=conversation(null);service.automatic(k);
        time.set(NOW.plusSeconds(60));outbound(k,"HUMAN","SENT",true);failAudit.set(true);
        assertThrows(IllegalStateException.class,()->service.recordHumanResponse(k));
        assertEquals(0,count("select count(*) from conversations where first_human_response_at is not null"));
        assertEquals(0,count("select count(*) from conversation_episodes where first_human_response_at is not null"));
        assertEquals(1,count("select count(*) from routing_attempts where state='OFFERED'"));
        failAudit.set(false);assertEquals(Outcome.ANSWERED,service.recordHumanResponse(k).outcome());
    }
    @Test void auditFailureRollsBackActualConversationAndAttempt(){
        var k=conversation(null);failAudit.set(true);
        assertThrows(IllegalStateException.class,()->service.automatic(k));
        assertNull(assignee(k));assertEquals(0,count("select count(*) from routing_attempts"));
        assertEquals(0,count("select count(*) from conversation_events"));assertEquals(0,count("select count(*) from conversation_test_audit"));
        failAudit.set(false);assertEquals(A,service.automatic(k).sellerId());
    }
    @Test void escalationAndAlertUseCurrentMasterAndSupervisorRole(){
        var k=conversation(null);service.automatic(k);
        for(int i=1;i<=3;i++){time.set(NOW.plusSeconds(i*300));service.processDue(k);if(i<3)service.processDue(k);}
        assertEquals(1,count("select count(*) from conversations where state='ESCALATED'"));
        assertEquals(1,count("select count(*) from conversation_events where event_type='conversation.escalated'"));
        alerts.set(new ConversationRoutingDomain.AlertGrant(grant("alert.resolve"),true,Set.of()));
        assertEquals(1,service.alerts(10).size());
        principal.set(new Principal(SUP,0));
        alerts.set(new ConversationRoutingDomain.AlertGrant(grant("alert.resolve"),false,Set.of(TEAM)));
        assertEquals(1,service.alerts(10).size());
        alerts.set(new ConversationRoutingDomain.AlertGrant(grant("alert.resolve"),false,Set.of(OTHER)));
        assertThrows(com.atlantic.crm.identity.IdentityException.class,()->service.alerts(10));
        alerts.set(new ConversationRoutingDomain.AlertGrant(grant("alert.resolve"),true,Set.of()));
        assertThrows(com.atlantic.crm.identity.IdentityException.class,()->service.alerts(10));
    }
}


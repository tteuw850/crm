package com.atlantic.crm.routing;

import com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.identity.IdentityDtos.*;
import com.atlantic.crm.identity.IdentityException;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

@Testcontainers
class RoutingCoordinatorPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("routing_a215_a217_test");
    static JdbcTemplate jdbc;
    static JdbcTransactionManager manager;
    static final UUID TEAM=UUID.fromString("00000000-0000-4000-8000-000000000010"),
        OTHER=UUID.fromString("00000000-0000-4000-8000-000000000011"),
        A=UUID.fromString("00000000-0000-4000-8000-000000000001"),
        B=UUID.fromString("00000000-0000-4000-8000-000000000002"),
        C=UUID.fromString("00000000-0000-4000-8000-000000000003");
    static final Instant START=Instant.parse("2026-11-30T13:00:00Z");
    final AtomicReference<Instant> instant=new AtomicReference<>(START);
    final Clock clock=new Clock(){
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return Clock.fixed(instant(),zone);}
        public Instant instant(){return instant.get();}
    };
    final AtomicBoolean allowed=new AtomicBoolean(true),job=new AtomicBoolean(true),failTransition=new AtomicBoolean(false);
    final AtomicReference<AlertAccess> alertAccess=new AtomicReference<>(new AlertAccess(true,true,Set.of()));
    final AtomicReference<BusinessCalendar> calendar=new AtomicReference<>(new BusinessCalendar(Set.of()));
    RoutingCoordinator coordinator;
    RoutingWorker worker;

    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||
           !DB.getJdbcUrl().split("[?]",2)[0].endsWith("/routing_a215_a217_test"))
            throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        jdbc=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);
        new ResourceDatabasePopulator(new ClassPathResource("routing/routing-test-schema.sql")).execute(ds);
    }
    @BeforeEach void setup(){
        jdbc.execute("truncate routing_alerts,routing_attempt_clocks,routing_attempts,routing_cycles,routing_cursors,routing_test_events,routing_test_sellers,routing_test_conversations");
        seller(C,TEAM);seller(B,TEAM);seller(A,TEAM);
        coordinator=createCoordinator();worker=new RoutingWorker(coordinator);
    }
    RoutingCoordinator createCoordinator(){return new RoutingCoordinator(new JdbcRoutingStore(jdbc),new FixturePort(),clock,manager);}
    void seller(UUID id,UUID team){jdbc.update("insert into routing_test_sellers values (?,?,'ACTIVE',true,'PARTICIPATING',true)",id,team);}
    Key conversation(UUID team,UUID portfolio){
        var k=new Key(UUID.randomUUID(),UUID.randomUUID(),team);
        jdbc.update("insert into routing_test_conversations(id,episode_id,team_id,channel_id,channel_identity_id,portfolio_owner,state,version,created_at) values (?,?,?,?,?,?,'WAITING',0,?)",
            k.conversationId(),k.episodeId(),team,UUID.randomUUID(),UUID.randomUUID(),portfolio,Timestamp.from(START.minusSeconds(86400*30)));
        return k;
    }
    void advance(long seconds){instant.updateAndGet(i->i.plusSeconds(seconds));}
    long count(String sql,Object... args){return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,args));}
    String state(Key k){return jdbc.queryForObject("select state from routing_cycles where conversation_id=?",String.class,k.conversationId());}
    UUID assignee(Key k){return jdbc.queryForObject("select assignee_id from routing_test_conversations where id=?",UUID.class,k.conversationId());}
    int expired(Key k){return jdbc.queryForObject("select expired from routing_cycles where conversation_id=?",Integer.class,k.conversationId());}
    void pause(UUID seller){jdbc.update("update routing_test_sellers set routing_status='PAUSED' where id=?",seller);}
    List<Result> race(Callable<Result> call)throws Exception{
        var start=new CountDownLatch(1);
        try(var ex=Executors.newFixedThreadPool(2)){
            Callable<Result> task=()->{start.await();return call.call();};
            var a=ex.submit(task);var b=ex.submit(task);start.countDown();
            return List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
        }
    }

    class FixturePort implements DomainPort{
        public Optional<Locked> lock(Key k,Operation operation){
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            if(!allowed.get())return Optional.empty();
            var rows=jdbc.query("select * from routing_test_conversations where id=? for update",(r,n)->{
                var created=r.getTimestamp("created_at").toInstant();
                var response=r.getTimestamp("first_human_response_at");
                var c=new Conversation(r.getObject("id",UUID.class),r.getObject("channel_id",UUID.class),
                    r.getObject("channel_identity_id",UUID.class),r.getObject("contact_id",UUID.class),null,
                    r.getObject("team_id",UUID.class),r.getObject("assignee_id",UUID.class),
                    State.valueOf(r.getString("state")),r.getLong("version"),r.getObject("episode_id",UUID.class),
                    created,created,created,created,response==null?null:response.toInstant(),null);
                // Database-backed roster revalidated under lock, sorted to make lock acquisition stable.
                var roster=jdbc.query("select * from routing_test_sellers where team_id=? order by id for update",(sr,i)->
                    new RoutingSelector.Seller(sr.getObject("id",UUID.class),UserStatus.valueOf(sr.getString("status")),
                        SellerType.INTERNAL,sr.getBoolean("profile_active"),RoutingStatus.valueOf(sr.getString("routing_status")),
                        Set.of(sr.getObject("team_id",UUID.class)),sr.getBoolean("authorized")),c.teamId());
                return new Locked(new RoutingSelector.Snapshot(c,new ChannelRef(c.channelId(),"WHATSAPP_OFFICIAL","FAKE",null,List.of(c.teamId())),
                    true,true,r.getObject("portfolio_owner",UUID.class),roster,null),r.getBoolean("channel_enabled"),calendar.get());
            },k.conversationId());
            return rows.stream().findFirst();
        }
        public void transition(Conversation c,Operation operation,Transition change,UUID seller,Instant now){
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            UUID assigned=change==Transition.OFFER?seller:null;
            var state=change==Transition.ESCALATE?"ESCALATED":"WAITING";
            int n=jdbc.update("""
                update routing_test_conversations set assignee_id=?,state=?,version=version+1
                where id=? and episode_id=? and team_id=? and version=? and first_human_response_at is null
                and assignee_id is not distinct from ?
                """,assigned,state,c.id(),c.episodeId(),c.teamId(),c.version(),c.assigneeId());
            if(n!=1)throw new IllegalStateException("STALE_CONVERSATION");
            jdbc.update("insert into routing_test_events values (?,?,?,?,?)",UUID.randomUUID(),c.id(),c.version()+1,change.name(),seller);
            if(failTransition.get())throw new IllegalStateException("synthetic event failure");
        }
        public void recordFirstResponse(Conversation c,Operation operation,Instant first,Instant now){
            assertEquals(first,c.firstHumanResponseAt());
        }
        public boolean workerApproved(){return job.get();}
        public AlertAccess alertAccess(){return alertAccess.get();}
    }

    @Test void technicalTransactionRevalidatesGrantAndCommitsAuditAtomically(){
        seller(UUID.randomUUID(),OTHER);
        Key a=conversation(TEAM,null),b=conversation(OTHER,null);
        coordinator.automatic(a);coordinator.automatic(b);advance(300);
        jdbc.execute("create table if not exists technical_audit_test_guard(id uuid primary key)");
        jdbc.execute("create table if not exists audit_events(id uuid primary key,actor_user_id uuid,actor_type text not null check(actor_type in ('HUMAN','ANONYMOUS','TECHNICAL')),action text not null,target_type text not null,target_id uuid,outcome text not null,reason_code text,correlation_id uuid not null,created_at timestamptz not null,metadata jsonb not null,check(actor_type<>'TECHNICAL' or actor_user_id is null))");
        jdbc.update("delete from audit_events");
        var grant=new AtomicReference<>(new RoutingTechnicalAccess.Grant("routing-worker",1,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(TEAM)));
        var access=new RoutingTechnicalAccess(()->Optional.ofNullable(grant.get()));
        var audit=new JdbcRoutingTechnicalAudit(jdbc,tools.jackson.databind.json.JsonMapper.builder().build());
        AtomicBoolean revoke=new AtomicBoolean(),failAudit=new AtomicBoolean();
        RoutingTechnicalTransaction.Effect effect=(due,g)->{
            // Test-only effect, not the real conversation transition. Exercise same JDBC transaction.
            jdbc.update("update routing_test_conversations set version=version+1 where id=?",due.key().conversationId());
            if(revoke.get())grant.set(new RoutingTechnicalAccess.Grant("routing-worker",2,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(OTHER)));
            return new Result(Outcome.EXPIRED,null,null);
        };
        var boundary=new RoutingTechnicalTransaction(new JdbcRoutingStore(jdbc),access,effect,e->{if(failAudit.get())throw new IllegalStateException("synthetic audit failure");audit.append(e);},clock,manager);
        var batch=boundary.scan(1,null);assertEquals(1,batch.items().size());assertEquals(a,batch.items().getFirst().key());
        var due=batch.items().getFirst();
        assertThrows(IdentityException.class,()->boundary.process(new Due(b,due.at(),due.state(),due.expired()),1));
        long version=count("select version from routing_test_conversations where id=?",a.conversationId());
        failAudit.set(true);assertThrows(IllegalStateException.class,()->boundary.process(due,1));assertEquals(version,count("select version from routing_test_conversations where id=?",a.conversationId()));assertEquals(0,count("select count(*) from audit_events"));
        failAudit.set(false);revoke.set(true);assertThrows(IdentityException.class,()->boundary.process(due,1));assertEquals(version,count("select version from routing_test_conversations where id=?",a.conversationId()));
        assertThrows(IdentityException.class,()->boundary.scan(1,batch.next()));assertThrows(IdentityException.class,()->boundary.process(due,1));
        revoke.set(false);grant.set(new RoutingTechnicalAccess.Grant("routing-worker",3,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(TEAM)));
        assertEquals(Outcome.EXPIRED,boundary.process(due,3).outcome());assertEquals(version+1,count("select version from routing_test_conversations where id=?",a.conversationId()));
        assertEquals(1,count("select count(*) from audit_events where actor_type='TECHNICAL' and actor_user_id is null and target_id=? and metadata->>'actorCode'='routing-worker' and metadata->>'grantVersion'='3' and metadata->>'teamId'=?",a.conversationId(),TEAM.toString()));
        assertThrows(IllegalStateException.class,()->audit.append(access.audit(a,UUID.randomUUID(),clock.instant(),Outcome.EXPIRED)));
        assertEquals(1,count("select count(*) from audit_events"));
    }
    @Test void technicalScanRestrictsSqlBeforePagination(){
        seller(UUID.randomUUID(),OTHER);
        Key a=conversation(TEAM,null),b=conversation(OTHER,null);
        assertEquals(Outcome.ASSIGNED,coordinator.automatic(a).outcome());assertEquals(Outcome.ASSIGNED,coordinator.automatic(b).outcome());advance(300);
        var access=new RoutingTechnicalAccess(()->Optional.of(new RoutingTechnicalAccess.Grant("routing-worker",1,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(TEAM))));
        var rows=new TransactionTemplate(manager).execute(s->access.scan(new JdbcRoutingStore(jdbc),instant.get(),1,null));
        assertEquals(1,rows.size());assertEquals(a,rows.getFirst().key());assertThrows(IdentityException.class,()->access.requireProcess(b));
    }
    @Test void portfolioPriorityAndManualDoNotAdvancePersistentCursor(){
        var first=conversation(TEAM,B);assertEquals(B,coordinator.automatic(first).sellerId());
        var second=conversation(TEAM,null);assertEquals(A,coordinator.manual(second,A).sellerId());
        var third=conversation(TEAM,null);assertEquals(A,coordinator.automatic(third).sellerId());
        var fourth=conversation(TEAM,null);assertEquals(B,createCoordinator().automatic(fourth).sellerId());
        assertEquals(4,count("select count(*) from routing_attempts"));
    }
    @Test void concurrentInitialAssignmentIsUnique()throws Exception{
        var k=conversation(TEAM,null);
        var results=race(()->coordinator.automatic(k));
        assertEquals(1,results.stream().filter(x->x.outcome()==Outcome.ASSIGNED).count());
        assertEquals(1,count("select count(*) from routing_attempts"));
        assertEquals(1,count("select count(*) from routing_test_events"));
        assertEquals(A,assignee(k));
    }
    @Test void concurrentDifferentConversationsUseDifferentRotationSlots()throws Exception{
        var a=conversation(TEAM,null);var b=conversation(TEAM,null);
        var keys=new ConcurrentLinkedQueue<>(List.of(a,b));
        var results=race(()->coordinator.automatic(keys.remove()));
        assertEquals(Set.of(A,B),Set.of(results.get(0).sellerId(),results.get(1).sellerId()));
        assertEquals(2,count("select count(*) from routing_attempts"));
    }
    @Test void revalidatesPauseAndChannelEligibilityAtAssignment(){
        var a=conversation(TEAM,A);pause(A);
        jdbc.update("update routing_test_sellers set authorized=false where id=?",B);
        assertEquals(C,coordinator.automatic(a).sellerId());
        var b=conversation(TEAM,null);jdbc.update("update routing_test_conversations set channel_enabled=false where id=?",b.conversationId());
        assertEquals(Outcome.BLOCKED,coordinator.automatic(b).outcome());
        assertNull(assignee(b));
    }
    @Test void noCoverageAndOutsideHoursDoNotInventAttempts(){
        pause(A);pause(B);pause(C);
        var k=conversation(TEAM,null);
        assertEquals(Outcome.NO_COVERAGE,coordinator.automatic(k).outcome());
        assertEquals(0,count("select count(*) from routing_attempts"));
        instant.set(Instant.parse("2026-11-30T10:59:00Z"));
        assertEquals(Outcome.OUTSIDE_HOURS,coordinator.automatic(k).outcome());
        assertNull(assignee(k));
    }
    @Test void deadlinePersistsAcrossRestartAndHoliday(){
        instant.set(Instant.parse("2026-12-04T20:58:00Z"));
        calendar.set(new BusinessCalendar(Set.of(LocalDate.of(2026,12,7))));
        var k=conversation(TEAM,null);coordinator.automatic(k);
        var deadline=jdbc.queryForObject("select deadline from routing_attempts where conversation_id=?",Timestamp.class,k.conversationId()).toInstant();
        assertEquals(Instant.parse("2026-12-08T11:03:00Z"),deadline);
        instant.set(deadline.minusSeconds(1));
        assertTrue(new RoutingWorker(createCoordinator()).runBatch(10,null).items().isEmpty());
        instant.set(deadline);
        assertEquals(Outcome.EXPIRED,new RoutingWorker(createCoordinator()).runBatch(10,null).items().getFirst().outcome());
        assertEquals(1,expired(k));
    }
    @Test void calendarChangePreservesConsumedTimeAndPersistsAcrossRestart(){
        instant.set(Instant.parse("2026-12-04T20:58:00Z"));
        var k=conversation(TEAM,null);coordinator.automatic(k);
        instant.set(Instant.parse("2026-12-07T11:01:00Z")); // 2 Friday + 1 Monday already consumed
        calendar.set(new BusinessCalendar(Set.of(LocalDate.of(2026,12,7))));
        assertEquals(Outcome.BLOCKED,coordinator.processDue(k).outcome());
        assertEquals(Outcome.RECALCULATED,coordinator.recalculateCalendar(k).outcome());
        var deadline=jdbc.queryForObject("select deadline from routing_attempts where conversation_id=?",Timestamp.class,k.conversationId()).toInstant();
        assertEquals(Instant.parse("2026-12-08T11:02:00Z"),deadline);
        assertEquals(120000000L,count("select remaining_micros from routing_attempt_clocks"));
        assertEquals(Outcome.NOT_DUE,createCoordinator().recalculateCalendar(k).outcome());
        instant.set(deadline);assertEquals(Outcome.EXPIRED,createCoordinator().processDue(k).outcome());
    }
    @Test void removingHolidayDoesNotConsumeTimeRetroactively(){
        instant.set(Instant.parse("2026-12-04T20:58:00Z"));
        calendar.set(new BusinessCalendar(Set.of(LocalDate.of(2026,12,7))));
        var k=conversation(TEAM,null);coordinator.automatic(k);
        instant.set(Instant.parse("2026-12-07T15:00:00Z"));
        calendar.set(new BusinessCalendar(Set.of()));
        assertEquals(Outcome.RECALCULATED,coordinator.recalculateCalendar(k).outcome());
        assertEquals(Instant.parse("2026-12-07T15:03:00Z"),jdbc.queryForObject("select deadline from routing_attempts where conversation_id=?",Timestamp.class,k.conversationId()).toInstant());
    }
    @Test void threeEffectiveExpirationsEscalateOnceAndNoFourth(){
        var k=conversation(TEAM,null);coordinator.automatic(k);
        for(int i=1;i<=3;i++){
            advance(300);
            assertEquals(i==3?Outcome.ESCALATED:Outcome.EXPIRED,worker.runBatch(10,null).items().getFirst().outcome());
            assertEquals(i,expired(k));
            if(i<3)assertEquals(Outcome.ASSIGNED,worker.runBatch(10,null).items().getFirst().outcome());
        }
        assertEquals("ESCALATED",state(k));assertNull(assignee(k));
        assertEquals(3,count("select count(*) from routing_attempts where state='EXPIRED'"));
        assertEquals(1,count("select count(*) from routing_alerts"));
        assertEquals(Outcome.ALREADY_TERMINAL,coordinator.automatic(k).outcome());
        advance(300);assertTrue(worker.runBatch(10,null).items().isEmpty());
    }
    @Test void concurrentExpiryCannotCountTwiceOrExpireNewAttempt() throws Exception {
        var k=conversation(TEAM,null);coordinator.automatic(k);advance(300);
        var results=race(()->coordinator.processDue(k));
        assertEquals(1,results.stream().filter(r->r.outcome()==Outcome.EXPIRED).count());
        assertEquals(1,expired(k));
        assertEquals(1,count("select count(*) from routing_attempts where state='EXPIRED'"));
        assertEquals(Outcome.NOT_DUE,coordinator.processDue(k).outcome());
    }
    @Test void twoWorkersWithSameDueSnapshotCannotAdvanceNextStep() throws Exception {
        var k=conversation(TEAM,null);coordinator.automatic(k);advance(300);
        var due=coordinator.due(10,null).getFirst();
        var results=race(()->coordinator.processDue(due));
        assertEquals(1,results.stream().filter(r->r.outcome()==Outcome.EXPIRED).count());
        assertEquals(1,results.stream().filter(r->r.outcome()==Outcome.NOT_DUE).count());
        assertEquals("WAITING",state(k));assertEquals(1,count("select count(*) from routing_attempts"));
        assertEquals(Outcome.ASSIGNED,worker.runBatch(10,null).items().getFirst().outcome());
    }
    @Test void acceptedHumanResponseUnderLockWinsConcurrentExpiry()throws Exception{
        var k=conversation(TEAM,null);coordinator.automatic(k);advance(300);
        var written=new CountDownLatch(1);var expiryStarted=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var response=pool.submit(()->new TransactionTemplate(manager).execute(st->{
                jdbc.update("update routing_test_conversations set first_human_response_at=? where id=?",Timestamp.from(instant.get()),k.conversationId());
                written.countDown();try{assertTrue(expiryStarted.await(10,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                return coordinator.recordHumanResponse(k);
            }));
            var expiry=pool.submit(()->{assertTrue(written.await(10,TimeUnit.SECONDS));expiryStarted.countDown();return coordinator.processDue(k);});
            assertEquals(Outcome.ANSWERED,response.get(15,TimeUnit.SECONDS).outcome());
            assertEquals(Outcome.ALREADY_TERMINAL,expiry.get(15,TimeUnit.SECONDS).outcome());
        }
        assertEquals("ANSWERED",state(k));assertEquals(0,expired(k));assertEquals(0,count("select count(*) from routing_alerts"));
    }
    @Test void verifiedHumanResponseStopsCycleAndSurvivesRestart(){
        var k=conversation(TEAM,null);coordinator.automatic(k);advance(120);
        var tx=new TransactionTemplate(manager);
        tx.executeWithoutResult(s->{
            jdbc.update("update routing_test_conversations set first_human_response_at=? where id=?",Timestamp.from(instant.get()),k.conversationId());
            assertEquals(Outcome.ANSWERED,coordinator.recordHumanResponse(k).outcome());
        });
        assertEquals("ANSWERED",state(k));assertEquals(0,expired(k));
        assertEquals(1,count("select count(*) from routing_attempts where state='ANSWERED'"));
        advance(600);assertTrue(new RoutingWorker(createCoordinator()).runBatch(10,null).items().isEmpty());
        assertEquals(Outcome.ALREADY_TERMINAL,coordinator.recordHumanResponse(k).outcome());
    }
    @Test void noResponseProofDoesNotStopAttemptAndWorkerChecksCurrentProof(){
        var k=conversation(TEAM,null);coordinator.automatic(k);
        assertEquals(Outcome.NOT_DUE,coordinator.recordHumanResponse(k).outcome());
        advance(60);jdbc.update("update routing_test_conversations set first_human_response_at=? where id=?",Timestamp.from(instant.get()),k.conversationId());
        advance(300);assertEquals(Outcome.ANSWERED,worker.runBatch(10,null).items().getFirst().outcome());
        assertEquals(0,expired(k));assertEquals(0,count("select count(*) from routing_alerts"));
    }
    @Test void expiredPortfolioOwnerFallsBackToAnotherSeller(){
        var k=conversation(TEAM,B);assertEquals(B,coordinator.automatic(k).sellerId());advance(300);
        assertEquals(Outcome.EXPIRED,coordinator.processDue(k).outcome());
        assertEquals(A,coordinator.processDue(k).sellerId());
    }
    @Test void onlyPreviousExpiredSellerDoesNotCreateAutomaticRetry(){
        pause(B);pause(C);var k=conversation(TEAM,A);coordinator.automatic(k);advance(300);
        assertEquals(Outcome.EXPIRED,coordinator.processDue(k).outcome());
        assertEquals(Outcome.NO_COVERAGE,coordinator.processDue(k).outcome());
        assertEquals(1,expired(k));assertEquals(1,count("select count(*) from routing_attempts"));
    }
    @Test void missingCoverageAfterExpiryDoesNotCountAndRetriesLater(){
        var k=conversation(TEAM,null);coordinator.automatic(k);
        pause(A);pause(B);pause(C);advance(300);
        assertEquals(Outcome.EXPIRED,coordinator.processDue(k).outcome());
        assertEquals(Outcome.NO_COVERAGE,worker.runBatch(10,null).items().getFirst().outcome());
        assertEquals(1,expired(k));assertEquals(1,count("select count(*) from routing_attempts"));
        assertTrue(worker.runBatch(10,null).items().isEmpty());
        jdbc.update("update routing_test_sellers set routing_status='PARTICIPATING' where id=?",B);
        advance(60);assertEquals(Outcome.ASSIGNED,worker.runBatch(10,null).items().getFirst().outcome());
        assertEquals(B,assignee(k));
    }
    @Test void assignmentAndCursorRollbackOnDomainFailure(){
        var k=conversation(TEAM,null);failTransition.set(true);
        assertThrows(IllegalStateException.class,()->coordinator.automatic(k));
        assertNull(assignee(k));assertEquals(0,count("select count(*) from routing_cycles"));
        assertEquals(0,count("select count(*) from routing_cursors"));assertEquals(0,count("select count(*) from routing_test_events"));
        failTransition.set(false);assertEquals(A,coordinator.automatic(k).sellerId());
    }
    @Test void expirationRollbackAndWorkerRecovery(){
        var k=conversation(TEAM,null);coordinator.automatic(k);advance(300);failTransition.set(true);
        var item=worker.runBatch(10,null).items().getFirst();assertEquals("ROUTING_PROCESS_FAILED",item.errorCode());
        assertEquals("OFFERED",state(k));assertEquals(A,assignee(k));assertEquals(0,expired(k));
        failTransition.set(false);assertEquals(Outcome.EXPIRED,new RoutingWorker(createCoordinator()).runBatch(10,null).items().getFirst().outcome());
        assertEquals(1,expired(k));
    }
    @Test void alertScopeIsMasterOrAuthorizedSupervisorOfTeam(){
        var k=conversation(TEAM,null);coordinator.automatic(k);
        for(int i=1;i<=3;i++){advance(300);coordinator.processDue(k);if(i<3)coordinator.processDue(k);}
        assertEquals(1,coordinator.alerts(10).size());
        alertAccess.set(new AlertAccess(true,false,Set.of(TEAM)));assertEquals(1,coordinator.alerts(10).size());
        alertAccess.set(new AlertAccess(true,false,Set.of(OTHER)));assertTrue(coordinator.alerts(10).isEmpty());
        alertAccess.set(new AlertAccess(false,true,Set.of()));assertEquals(403,assertThrows(IdentityException.class,()->coordinator.alerts(10)).status());
    }
    @Test void revokedJobAndDeniedDomainCannotMutate(){
        var k=conversation(TEAM,null);allowed.set(false);
        assertEquals(Outcome.BLOCKED,coordinator.automatic(k).outcome());assertNull(assignee(k));
        allowed.set(true);coordinator.automatic(k);advance(300);job.set(false);
        assertEquals(Outcome.BLOCKED,coordinator.processDue(k).outcome());
        assertThrows(IdentityException.class,()->worker.runBatch(10,null));assertEquals(0,expired(k));
    }
    @Test void staleEpisodeAndManualReassignmentCannotBeOverwritten(){
        var k=conversation(TEAM,null);coordinator.automatic(k);advance(300);
        assertEquals(Outcome.BLOCKED,coordinator.processDue(new Key(k.conversationId(),UUID.randomUUID(),TEAM)).outcome());
        jdbc.update("update routing_test_conversations set assignee_id=?,version=version+1 where id=?",B,k.conversationId());
        assertEquals(Outcome.CANCELLED,coordinator.processDue(k).outcome());
        assertEquals(B,assignee(k));assertEquals(0,expired(k));
    }
}



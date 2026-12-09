package com.atlantic.crm.proposal;

import com.atlantic.crm.auth.*;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.security.filter.*;
import com.atlantic.crm.shared.ApiProblems;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.request.*;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.proposal.ProposalModel.*;
import static com.atlantic.crm.proposal.ProposalService.*;

@Testcontainers
class ProposalPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("proposal_a119_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A119-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(READ,CREATE,ASSIGN,REVISE,STATE,ACCEPT,HISTORY,CUSTOMER,OPPORTUNITY,DOCUMENT,SIMULATE);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    ProposalService service;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    ProposalTestDatabase.Audit audit;
    Set<String> approved;
    boolean creationAllowed,priceAllowed,destinationAllowed,revisionAllowed,transitionAllowed,acceptanceAllowed,documentAllowed,simulationAllowed;
    Set<String> referencesAllowed;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/proposal_a119_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);ProposalTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate proposal_documents,proposal_fake_dispatches,proposal_history,proposal_items,proposal_revisions,proposals,opportunity_stage_history,opportunities,leads,seller_profiles,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
        for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"))
            j.update("insert into roles values(?,?,true)",UUID.randomUUID(),role);
        for(String cap:CAPABILITIES){
            UUID p=UUID.randomUUID();j.update("insert into permissions values(?,?)",p,cap);
            for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"))
                j.update("insert into role_permissions values(?,(select id from roles where code=?),?,null)",UUID.randomUUID(),role,p);
        }
        teamA=team("A");teamB=team("B");master=user("master","MASTER",teamA);supervisor=user("supervisor","SUPERVISOR",teamA);
        seller=user("seller","SELLER_INTERNAL",teamA);peer=user("peer","SELLER_INTERNAL",teamA);outsider=user("outsider","SELLER_INTERNAL",teamB);
        external=user("external","SELLER_EXTERNAL",teamA);
        audit=new ProposalTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);creationAllowed=true;priceAllowed=true;destinationAllowed=true;revisionAllowed=false;transitionAllowed=false;acceptanceAllowed=false;documentAllowed=false;simulationAllowed=false;referencesAllowed=new HashSet<>();
        service=new ProposalService(new JdbcProposalRepository(j),sessions,policy(),
            new ProposalTestDatabase.Receipts(j),audit,new IdentityCursor(key()),JSON,CLOCK,manager);
    }
    UUID team(String name){UUID id=UUID.randomUUID();j.update("insert into teams values(?,?,true)",id,name);return id;}
    UUID user(String name,String role,UUID team){
        UUID id=UUID.randomUUID();j.update("insert into users values(?,?,?,?,?,'ACTIVE',0,0)",id,name,name+"@example.test",name+"@example.test",hash);
        j.update("insert into user_roles values(?,?,(select id from roles where code=?),null)",UUID.randomUUID(),id,role);
        j.update("insert into team_members values(?,?,?,null)",UUID.randomUUID(),team,id); if(role.startsWith("SELLER_"))j.update("insert into seller_profiles values(?,?,?,true,'NOT_APPLICABLE')",UUID.randomUUID(),id,role.substring(7));return id;
    }
    Session signIn(UUID id){
        String email=j.queryForObject("select email from users where id=?",String.class,id);
        return new Session(id,login.login(email,PASSWORD,"test-peer").token());
    }
    <T>T as(Session s,Supplier<T> f){
        var req=new MockHttpServletRequest();req.setCookies(new Cookie(http.sessionCookieName(),s.token()));
        var attrs=new ServletRequestAttributes(req);RequestAttributes old=RequestContextHolder.getRequestAttributes();
        RequestContextHolder.setRequestAttributes(attrs);try{return f.get();}finally{
            attrs.requestCompleted();if(old==null)RequestContextHolder.resetRequestAttributes();else RequestContextHolder.setRequestAttributes(old);}
    }
    ProposalPolicy policy(){return new ProposalPolicy(){
        public boolean approved(String r,String c,Scope s){return approved.contains(c);}
        public boolean downloadApproved(String r,Scope s,Revision v){return documentAllowed;}
        public boolean simulationApproved(String r,Scope s,State state,Revision v,Instant now){return simulationAllowed;}
        public boolean assigneeEligible(UUID a,UUID d,UUID t){return destinationAllowed;}
        public boolean referenceReadApproved(String r,String c,Scope s){return referencesAllowed.contains(c);}
        public boolean creationApproved(String r,UUID c,UUID o,Calculated d,Instant now){return creationAllowed;}
        public boolean priceApproved(String r,Calculated d,Instant now){return priceAllowed&&d.discount().compareTo(new BigDecimal("100.00"))<=0;}
        public boolean revisionApproved(String r,State from,Calculated d,Instant now){return revisionAllowed&&Set.of(State.DRAFT,State.WAITING,State.COUNTEROFFER).contains(from);}
        public boolean transitionApproved(String r,State from,State to,Calculated d,Instant now){return transitionAllowed&&((from==State.DRAFT&&to==State.WAITING)||(from==State.WAITING&&(to==State.COUNTEROFFER||to==State.REJECTED)));}
        public boolean acceptanceApproved(String r,Calculated d,Instant sent,Instant now){return acceptanceAllowed&&d.validUntil()!=null&&!d.validUntil().isBefore(LocalDate.ofInstant(now,ZoneOffset.UTC));}
    };}
    static Terms terms(String title){return new Terms(title,LocalDate.parse("2027-01-15"),
        List.of(new LineInput("Synthetic item",new BigDecimal("2.500"),new BigDecimal("100.00")),
            new LineInput("Synthetic accessory",new BigDecimal("3"),new BigDecimal("20.25"))),new BigDecimal("10.75"));}
    static Create data(String title){return new Create(terms(title),null,null,null);}
    static UUID id(IdentityPorts.Receipt r){return UUID.fromString(JSON.readTree(r.json()).get("id").asText());}
    UUID create(Session s,String name,String key){return as(s,()->id(service.create(data(name),key)));}
    static Filter filter(String q,int limit,String cursor){return new Filter(q,null,null,limit,cursor);}
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    UUID customer(UUID owner,UUID team,boolean active){
        UUID id=UUID.randomUUID();j.update("insert into customers(id,kind,name,email,active,owner_user_id,team_id,version,created_at,updated_at) values(?,'PERSON','Synthetic',?,?,?, ?,0,now(),now())",id,id+"@example.test",active,owner,team);return id;
    }
    UUID opportunity(UUID owner,UUID team,UUID customer){
        UUID id=UUID.randomUUID();j.update("insert into opportunities(id,title,stage,outcome,assignee_id,team_id,customer_id,version,created_at,updated_at) values(?,'Synthetic','A','OPEN',?,?,?,0,now(),now())",id,owner,team,customer);return id;
    }
    ChangeState send(long version,int revision){return new ChangeState(version,revision,State.DRAFT,State.WAITING);}
    @Test void defaultDenyEvenMasterAndAnonymous(){
        status(401,()->service.list(filter(null,50,null)));
        Session m=signIn(master);approved.clear();
        status(403,()->as(m,()->service.create(data("Denied"),"deny")));
        status(403,()->as(m,()->service.list(filter(null,50,null))));
        assertThat(count("select count(*) from proposals")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='PROPOSAL' and outcome='DENIED'")).isEqualTo(3);
    }
    @Test void calculatesAndPersistsImmutableInitialRevisionAndReplay(){
        Session s=signIn(seller);creationAllowed=false;status(403,()->as(s,()->service.create(data("Denied"),"deny")));
        creationAllowed=true;priceAllowed=false;status(403,()->as(s,()->service.create(data("Denied"),"deny-price")));priceAllowed=true;
        var first=as(s,()->service.create(data("First"),"first"));assertThat(as(s,()->service.create(data("First"),"first"))).isEqualTo(first);
        status(409,()->as(s,()->service.create(data("Different"),"first")));
        UUID id=id(first);var v=as(s,()->service.get(id));assertThat(v.assigneeId()).isEqualTo(seller);assertThat(v.teamId()).isEqualTo(teamA);
        assertThat(v.state()).isEqualTo(State.DRAFT);assertThat(v.version()).isZero();assertThat(v.currentRevision().revision()).isEqualTo(1);
        var terms=v.currentRevision().terms();assertThat(terms.subtotal()).isEqualByComparingTo("310.75");assertThat(terms.discount()).isEqualByComparingTo("10.75");assertThat(terms.total()).isEqualByComparingTo("300.00");
        assertThat(terms.items()).hasSize(2);assertThat(terms.items().getFirst().subtotal()).isEqualByComparingTo("250.00");
        assertThat(terms.validUntil()).isEqualTo(LocalDate.parse("2027-01-15"));assertThat(count("select count(*) from proposals")).isEqualTo(1);
        assertThat(count("select count(*) from proposal_revisions")).isEqualTo(1);assertThat(count("select count(*) from proposal_items")).isEqualTo(2);
        assertThat(count("select count(*) from proposal_history")).isEqualTo(1);assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
    }
    @Test void scopedSearchFiltersAndCursorBinding(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider),sup=signIn(supervisor),m=signIn(master);
        UUID a=create(s,"Alpha","a"),b=create(s,"Beta","b"),c=create(p,"Peer","c"),d=create(o,"Other","d");
        var page=as(s,()->service.list(filter(null,1,null)));var rest=as(s,()->service.list(filter(null,1,page.nextCursor())));
        assertThat(List.of(page.items().getFirst().id(),rest.items().getFirst().id())).containsExactlyInAnyOrder(a,b);
        status(400,()->as(p,()->service.list(filter(null,1,page.nextCursor()))));status(400,()->as(s,()->service.list(filter("changed",1,page.nextCursor()))));
        assertThat(as(sup,()->service.list(filter(null,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(a,b,c);
        assertThat(as(m,()->service.list(filter(null,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(a,b,c,d);
        assertThat(as(s,()->service.list(new Filter("ALPHA",State.DRAFT,seller,50,null))).items()).extracting(View::id).containsExactly(a);
        assertThat(as(s,()->service.list(new Filter(null,null,peer,50,null))).items()).isEmpty();assertThat(as(s,()->service.list(filter("%",50,null))).items()).isEmpty();
        status(404,()->as(sup,()->service.get(d)));
    }
    @Test void assignedCreationRequiresSeparateCapabilityAndEligibleSeller(){
        Session s=signIn(seller),sup=signIn(supervisor),p=signIn(peer);
        Create forPeer=new Create(terms("Manual"),peer,null,null);
        status(403,()->as(s,()->service.create(forPeer,"own")));
        approved.remove(ASSIGN);status(403,()->as(sup,()->service.create(forPeer,"no-cap")));approved.add(ASSIGN);
        status(404,()->as(sup,()->service.create(new Create(terms("Outside"),outsider,null,null),"outside")));
        j.update("update seller_profiles set active=false where user_id=?",peer);
        status(404,()->as(sup,()->service.create(forPeer,"inactive")));
        j.update("update seller_profiles set active=true where user_id=?",peer);
        destinationAllowed=false;status(404,()->as(sup,()->service.create(forPeer,"policy")));destinationAllowed=true;
        UUID id=as(sup,()->id(service.create(forPeer,"assigned")));assertThat(as(p,()->service.get(id)).assigneeId()).isEqualTo(peer);
        status(404,()->as(s,()->service.get(id)));
    }
    @Test void linksRequireSeparateCurrentApprovalAndSamePortfolio(){
        Session s=signIn(seller);UUID own=customer(seller,teamA,true),other=customer(peer,teamA,true),inactive=customer(seller,teamA,false),different=customer(seller,teamA,true);
        UUID ownOpp=opportunity(seller,teamA,own),otherOpp=opportunity(peer,teamA,other);
        Create linked=new Create(terms("Linked"),null,own,ownOpp);
        status(404,()->as(s,()->service.create(linked,"no-grant")));
        referencesAllowed.addAll(Set.of(CUSTOMER,OPPORTUNITY));
        for(UUID hidden:List.of(other,inactive,UUID.randomUUID()))status(404,()->as(s,()->service.create(new Create(terms("Hidden"),null,hidden,null),"hidden")));
        status(404,()->as(s,()->service.create(new Create(terms("Hidden"),null,null,otherOpp),"hidden-opp")));
        status(404,()->as(s,()->service.create(new Create(terms("Mismatch"),null,different,ownOpp),"mismatch")));
        var receipt=as(s,()->service.create(linked,"link"));UUID id=id(receipt);
        assertThat(receipt.json()).doesNotContain(own.toString(),ownOpp.toString());
        assertThat(as(s,()->service.get(id)).customerId()).isEqualTo(own);assertThat(as(s,()->service.get(id)).opportunityId()).isEqualTo(ownOpp);
        referencesAllowed.clear();assertThat(as(s,()->service.get(id)).customerId()).isNull();assertThat(as(s,()->service.get(id)).opportunityId()).isNull();
        status(404,()->as(s,()->service.create(linked,"link")));transitionAllowed=true;status(404,()->as(s,()->service.state(id,send(0,1),"send")));
        referencesAllowed.addAll(Set.of(CUSTOMER,OPPORTUNITY));j.update("update opportunities set assignee_id=? where id=?",peer,ownOpp);
        status(404,()->as(s,()->service.state(id,send(0,1),"send")));
    }
    @Test void revisionsPreserveSnapshotsAndClearSentMarker(){
        Session s=signIn(seller);UUID id=create(s,"Version one","create");transitionAllowed=true;
        as(s,()->service.state(id,send(0,1),"send"));assertThat(as(s,()->service.get(id)).sentRevision()).isEqualTo(1);
        Revise n=new Revise(1,1,State.WAITING,terms("Version two"));
        status(403,()->as(s,()->service.revise(id,n,"revise")));revisionAllowed=true;
        var r=as(s,()->service.revise(id,n,"revise"));assertThat(as(s,()->service.revise(id,n,"revise"))).isEqualTo(r);
        status(409,()->as(s,()->service.revise(id,n,"stale")));
        var v=as(s,()->service.get(id));assertThat(v.currentRevision().revision()).isEqualTo(2);assertThat(v.version()).isEqualTo(2);assertThat(v.state()).isEqualTo(State.DRAFT);
        assertThat(v.sentRevision()).isNull();assertThat(v.sentAt()).isNull();assertThat(v.currentRevision().terms().title()).isEqualTo("Version two");
        assertThat(as(s,()->service.revision(id,1)).terms().title()).isEqualTo("Version one");
        assertThat(count("select count(*) from proposal_revisions")).isEqualTo(2);assertThat(count("select count(*) from proposal_items")).isEqualTo(4);
        status(409,()->as(s,()->service.accept(id,new Accept(2,1),"old")));status(409,()->as(s,()->service.accept(id,new Accept(2,2),"unsent")));
        assertThat(as(s,()->service.history(id,50,null)).items()).extracting(History::action).containsExactly("CREATE","STATE","REVISE");
    }
    @Test void transitionAcceptanceAndTerminalStateArePolicyGated(){
        Session s=signIn(seller);UUID id=create(s,"Accept","create");
        status(403,()->as(s,()->service.state(id,send(0,1),"send")));transitionAllowed=true;
        status(403,()->as(s,()->service.state(id,new ChangeState(0,1,State.DRAFT,State.COUNTEROFFER),"skip")));
        status(400,()->as(s,()->service.state(id,new ChangeState(0,1,State.DRAFT,State.ACCEPTED),"direct")));
        var sent=as(s,()->service.state(id,send(0,1),"send"));assertThat(as(s,()->service.state(id,send(0,1),"send"))).isEqualTo(sent);
        status(403,()->as(s,()->service.accept(id,new Accept(1,1),"accept")));acceptanceAllowed=true;
        var accepted=as(s,()->service.accept(id,new Accept(1,1),"accept"));assertThat(as(s,()->service.accept(id,new Accept(1,1),"accept"))).isEqualTo(accepted);
        var v=as(s,()->service.get(id));assertThat(v.state()).isEqualTo(State.ACCEPTED);assertThat(v.acceptedRevision()).isEqualTo(1);
        assertThat(v.acceptedBy()).isEqualTo(seller);assertThat(v.acceptedAt()).isEqualTo(CLOCK.instant());assertThat(v.currentRevision().terms().total()).isEqualByComparingTo("300.00");
        status(409,()->as(s,()->service.accept(id,new Accept(2,1),"new")));approved.remove(ACCEPT);status(403,()->as(s,()->service.accept(id,new Accept(1,1),"accept")));
        assertThat(as(s,()->service.history(id,50,null)).items()).extracting(History::version).containsExactly(0L,1L,2L);
    }
    @Test void counterofferRejectAndValidityRequireExplicitPolicy(){
        Session s=signIn(seller);UUID id=create(s,"Counter","create");transitionAllowed=true;acceptanceAllowed=true;
        as(s,()->service.state(id,send(0,1),"send"));
        as(s,()->service.state(id,new ChangeState(1,1,State.WAITING,State.COUNTEROFFER),"counter"));
        status(409,()->as(s,()->service.accept(id,new Accept(2,1),"counter-accept")));
        revisionAllowed=true;as(s,()->service.revise(id,new Revise(2,1,State.COUNTEROFFER,terms("Revised")),"revise"));
        as(s,()->service.state(id,send(3,2),"send2"));
        as(s,()->service.state(id,new ChangeState(4,2,State.WAITING,State.REJECTED),"reject"));
        status(409,()->as(s,()->service.accept(id,new Accept(5,2),"reject-accept")));
        assertThat(as(s,()->service.get(id)).state()).isEqualTo(State.REJECTED);
        Terms expired=new Terms("Expired",LocalDate.parse("2026-01-01"),terms("X").items(),BigDecimal.ZERO);
        UUID e=as(s,()->id(service.create(new Create(expired,null,null,null),"expired")));as(s,()->service.state(e,send(0,1),"expired-send"));
        status(403,()->as(s,()->service.accept(e,new Accept(1,1),"expired-accept")));
    }
    @Test void noCrossPortfolioHistorySnapshotOrMutation(){
        Session s=signIn(seller),p=signIn(peer);UUID id=create(s,"Private","create"),peerId=create(p,"Peer","peer");
        status(404,()->as(p,()->service.get(id)));status(404,()->as(p,()->service.revision(id,1)));
        status(404,()->as(p,()->service.history(id,10,null)));status(404,()->as(p,()->service.state(id,send(0,1),"state")));
        transitionAllowed=true;as(s,()->service.state(id,send(0,1),"send"));
        var h=as(s,()->service.history(id,1,null));assertThat(h.nextCursor()).isNotNull();
        status(400,()->as(p,()->service.history(peerId,1,h.nextCursor())));
        assertThat(as(s,()->service.history(id,1,h.nextCursor())).items()).extracting(History::version).containsExactly(1L);
        approved.remove(HISTORY);status(403,()->as(s,()->service.revision(id,1)));status(403,()->as(s,()->service.history(id,1,null)));
        assertThat(count("select count(*) from audit_events where target_type='PROPOSAL' and outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void auditFailureRollsBackSnapshotReceiptAndSessionRevocation(){
        Session s=signIn(seller);UUID id=create(s,"Rollback","create");revisionAllowed=true;
        Revise r=new Revise(0,1,State.DRAFT,terms("Rollback v2"));audit.fail.set(true);status(503,()->as(s,()->service.revise(id,r,"rollback")));
        assertThat(count("select count(*) from proposals where id=? and version=0 and revision=1",id)).isEqualTo(1);
        assertThat(count("select count(*) from proposal_revisions")).isEqualTo(1);assertThat(count("select count(*) from proposal_items")).isEqualTo(2);
        assertThat(count("select count(*) from proposal_history")).isEqualTo(1);assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where target_type='PROPOSAL' and outcome='FAILURE'")).isEqualTo(1);
        as(s,()->service.revise(id,r,"rollback"));auth.logout(s.token());status(401,()->as(s,()->service.get(id)));
    }
    @Test void concurrentAcceptancePersistsSingleEffect() throws Exception {
        Session s=signIn(seller);UUID id=create(s,"Concurrent","create");transitionAllowed=true;acceptanceAllowed=true;as(s,()->service.state(id,send(0,1),"send"));
        try(var pool=Executors.newFixedThreadPool(2)){
            var go=new CountDownLatch(1);
            java.util.function.Function<String,Callable<Integer>> accept=k->()->{go.await();try{as(s,()->service.accept(id,new Accept(1,1),k));return 200;}catch(IdentityException e){return e.status();}};
            var a=pool.submit(accept.apply("one"));var b=pool.submit(accept.apply("two"));go.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(count("select count(*) from proposals where id=? and version=2 and state='ACCEPTED'",id)).isEqualTo(1);
        assertThat(count("select count(*) from proposal_history")).isEqualTo(3);assertThat(count("select count(*) from idempotency_records")).isEqualTo(3);
    }
    @Test void persistedCapabilityRevocationDeniesReplay(){
        Session s=signIn(seller);UUID id=create(s,"Revoked","create");revisionAllowed=true;
        Revise r=new Revise(0,1,State.DRAFT,terms("V2"));
        as(s,()->service.revise(id,r,"revise"));
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",REVISE);
        status(403,()->as(s,()->service.revise(id,r,"revise")));
        assertThat(as(s,()->service.get(id)).currentRevision().revision()).isEqualTo(2);
        assertThat(count("select count(*) from proposal_revisions")).isEqualTo(2);
    }
    @Test void concurrentSameRevisionKeyReturnsSameReceipt() throws Exception {
        Session s=signIn(seller);UUID id=create(s,"Concurrent revision","create");revisionAllowed=true;
        Revise r=new Revise(0,1,State.DRAFT,terms("Concurrent V2"));
        try(var pool=Executors.newFixedThreadPool(2)){
            var go=new CountDownLatch(1);
            Callable<IdentityPorts.Receipt> action=()->{go.await();return as(s,()->service.revise(id,r,"same"));};
            var a=pool.submit(action);var b=pool.submit(action);go.countDown();
            assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(b.get(20,TimeUnit.SECONDS));
        }
        assertThat(count("select count(*) from proposal_revisions")).isEqualTo(2);
        assertThat(count("select count(*) from proposal_history")).isEqualTo(2);
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(2);
    }
    @Test void httpControllerRealSessionAndCsrf() throws Exception {
        Session s=signIn(seller);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new ProposalController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());
        var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("title","Private HTTP","items",List.of(Map.of("description","Synthetic","quantity","2","unitValue","12.34"))));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/proposals").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","http").contentType("application/json").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var good=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/proposals").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(body);
        var result=mvc.perform(good).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        UUID id=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/proposals/"+id).cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/proposals/"+id+"/revisions/1").cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/proposals/"+id+"/history").cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    @Test void pdfImmutableAuthorizedAndRevoked(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider);UUID id=create(s,"Versão original","create");
        status(403,()->as(s,()->service.document(id,1)));documentAllowed=true;
        byte[] before=as(s,()->service.document(id,1));
        assertThat(new String(before,java.nio.charset.StandardCharsets.ISO_8859_1)).startsWith("%PDF-1.4");
        assertThat(as(s,()->service.document(id,1))).isEqualTo(before);
        status(404,()->as(p,()->service.document(id,1)));status(404,()->as(o,()->service.document(id,1)));
        revisionAllowed=true;as(s,()->service.revise(id,new Revise(0,1,State.DRAFT,terms("Versão alterada")),"revise"));
        assertThat(as(s,()->service.document(id,1))).isEqualTo(before);assertThat(as(s,()->service.document(id,2))).isNotEqualTo(before);
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",DOCUMENT);
        status(403,()->as(s,()->service.document(id,1)));
        assertThat(count("select count(*) from proposal_revisions")).isEqualTo(2);
    }
    @Test void fakeDispatchIdempotencyRollbackAndNoStateChange()throws Exception{
        Session s=signIn(seller),p=signIn(peer);UUID id=create(s,"Simulation","create");Simulate input=new Simulate(0,1);
        documentAllowed=true;status(403,()->as(s,()->service.simulate(id,input,"denied")));simulationAllowed=true;
        status(404,()->as(p,()->service.simulate(id,input,"other")));
        audit.fail.set(true);status(503,()->as(s,()->service.simulate(id,input,"rollback")));
        assertThat(count("select count(*) from proposal_fake_dispatches")).isZero();assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
        var receipt=as(s,()->service.simulate(id,input,"simulation"));assertThat(receipt.status()).isEqualTo(201);
        assertThat(as(s,()->service.simulate(id,input,"simulation"))).isEqualTo(receipt);
        var result=as(s,()->service.simulations(id,10,null)).items().getFirst();
        assertThat(result.status()).isEqualTo("SIMULATED");assertThat(result.documentSha256()).matches("[0-9a-f]{64}");
        assertThat(result.documentSha256()).isEqualTo(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(as(s,()->service.document(id,1)))));
        assertThat(count("select count(*) from proposal_fake_dispatches")).isEqualTo(1);
        assertThat(as(s,()->service.get(id)).state()).isEqualTo(State.DRAFT);assertThat(as(s,()->service.get(id)).sentRevision()).isNull();
        assertThat(as(s,()->service.get(id)).version()).isZero();
        revisionAllowed=true;as(s,()->service.revise(id,new Revise(0,1,State.DRAFT,terms("New")),"new-revision"));
        status(409,()->as(s,()->service.simulate(id,input,"stale")));
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",SIMULATE);
        status(403,()->as(s,()->service.simulate(id,input,"simulation")));
        assertThat(count("select count(*) from proposal_fake_dispatches")).isEqualTo(1);
    }
    @Test void pdfHttpRealSessionAndCsrf()throws Exception{
        Session s=signIn(seller),p=signIn(peer);UUID id=create(s,"Documento HTTP","create");documentAllowed=true;simulationAllowed=true;
        var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new ProposalController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());
        String path="/api/v1/proposals/"+id+"/revisions/1/document";
        var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentType("application/pdf"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store")).andReturn();
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(as(s,()->service.document(id,1)));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).cookie(new Cookie(http.sessionCookieName(),p.token())))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        var req=new MockHttpServletRequest();req.setCookies(cookie);
        var ac=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        String csrf=ac.csrf(req).getBody().csrfToken();
        String body="{\"expectedVersion\":0,\"expectedRevision\":1}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/proposals/"+id+"/simulations").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","fake").contentType("application/json").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/proposals/"+id+"/simulations").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","fake").contentType("application/json").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
    }

    @Test void legacyDocumentRemainsIdenticalAndPersistedBytesAreVerified(){
        Session s=signIn(seller);UUID id=create(s,"Legacy revision","create");
        // Model an existing pre-V2 revision, with an original simulation hash.
        j.update("update proposal_revisions set document_format='LEGACY_V1' where proposal_id=? and revision=1",id);
        var snapshot=as(s,()->service.revision(id,1));
        byte[] original=ProposalPdfLegacy.render(id,snapshot);
        j.update("insert into proposal_fake_dispatches(id,proposal_id,revision,document_sha256,actor_id,occurred_at,status) values(?,?,?,?,?,?,'SIMULATED')",UUID.randomUUID(),id,1,ProposalPdf.digest(original),seller,java.sql.Timestamp.from(CLOCK.instant()));
        documentAllowed=true;assertThat(as(s,()->service.document(id,1))).isEqualTo(original);
        revisionAllowed=true;as(s,()->service.revise(id,new Revise(0,1,State.DRAFT,terms("Versão Ω atual")),"revise"));
        assertThat(as(s,()->service.document(id,1))).isEqualTo(original);
        assertThat(as(s,()->service.document(id,2))).isNotEqualTo(original);
        assertThat(count("select count(*) from proposal_documents where proposal_id=?",id)).isEqualTo(2);
        j.update("update proposal_documents set pdf_bytes=? where proposal_id=? and revision=1",new byte[]{1,2,3,4,5},id);
        status(503,()->as(s,()->service.document(id,1)));
    }
    @Test void auditFailureRollsBackDocumentMaterialization(){
        Session s=signIn(seller);UUID id=create(s,"Audit PDF","create");documentAllowed=true;
        audit.fail.set(true);status(503,()->as(s,()->service.document(id,1)));
        assertThat(count("select count(*) from proposal_documents where proposal_id=?",id)).isZero();
        assertThat(as(s,()->service.document(id,1))).isNotEmpty();
        assertThat(count("select count(*) from proposal_documents where proposal_id=?",id)).isEqualTo(1);
    }
}

package com.atlantic.crm.opportunity;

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
import static com.atlantic.crm.opportunity.OpportunityModel.*;
import static com.atlantic.crm.opportunity.OpportunityService.*;

@Testcontainers
class OpportunityPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("opportunity_a118_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A118-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(READ,CREATE,UPDATE,ASSIGN,LINK,STAGE,OUTCOME,HISTORY,CUSTOMER,LEAD);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    OpportunityService service;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    OpportunityTestDatabase.Audit audit;
    Set<String> approved;
    boolean stagesAllowed,destinationAllowed,transitionAllowed,closeAllowed;
    Set<String> referencesAllowed;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/opportunity_a118_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);OpportunityTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate opportunity_stage_history,opportunities,leads,seller_profiles,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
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
        audit=new OpportunityTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);stagesAllowed=true;destinationAllowed=true;transitionAllowed=false;closeAllowed=false;referencesAllowed=new HashSet<>();
        service=new OpportunityService(new JdbcOpportunityRepository(j),sessions,policy(),
            new OpportunityTestDatabase.Receipts(j),audit,new IdentityCursor(key()),JSON,CLOCK,manager);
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
    OpportunityPolicy policy(){return new OpportunityPolicy(){
        public boolean approved(String r,String c,Scope s){return approved.contains(c);}
        public boolean assigneeEligible(UUID a,UUID d,UUID t){return destinationAllowed;}
        public boolean referenceReadApproved(String r,String c,Scope s){return referencesAllowed.contains(c);}
        public boolean initialApproved(String r,String s,Data d){return stagesAllowed&&"A".equals(s);}
        public boolean stageApproved(String r,String s){return stagesAllowed&&Set.of("A","B","C").contains(s);}
        public boolean dataApproved(String r,String s,Data d){return stagesAllowed&&(!"B".equals(s)||d.estimatedValue()!=null);}
        public boolean transitionApproved(String r,String f,String t,Data d){return transitionAllowed&&(("A".equals(f)&&"B".equals(t))||("B".equals(f)&&"C".equals(t)));}
        public boolean outcomeApproved(String r,String f,Outcome o,String reason,Data d){return closeAllowed&&"B".equals(f)&&(o==Outcome.WON&&reason==null||o==Outcome.LOST&&(reason==null||"TEST_LOSS".equals(reason)));}
    };}
    static Create data(String name){return new Create(new Data(name,new BigDecimal("1250.50"),LocalDate.parse("2027-01-15"),"Synthetic next action",LocalDate.parse("2026-12-01")),"A",null,null,null);}
    static UUID id(IdentityPorts.Receipt r){return UUID.fromString(JSON.readTree(r.json()).get("id").asText());}
    UUID create(Session s,String name,String key){return as(s,()->id(service.create(data(name),key)));}
    static Filter filter(String q,int limit,String cursor){return new Filter(q,null,null,limit,cursor);}
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    UUID customer(UUID owner,UUID team,boolean active){
        UUID id=UUID.randomUUID();j.update("insert into customers(id,kind,name,email,active,owner_user_id,team_id,version,created_at,updated_at) values(?,'PERSON','Synthetic',?,?,?, ?,0,now(),now())",id,id+"@example.test",active,owner,team);return id;
    }
    UUID lead(UUID owner,UUID team,UUID customer){
        UUID id=UUID.randomUUID();j.update("insert into leads(id,name,phone,state,assignee_id,team_id,customer_id,version,created_at,updated_at) values(?,'Synthetic','+5537999991234','WAITING',?,?,?,0,now(),now())",id,owner,team,customer);return id;
    }
    @Test void defaultDenyEvenMasterAndAnonymous(){
        status(401,()->service.list(filter(null,50,null)));
        Session m=signIn(master);approved.clear();
        status(403,()->as(m,()->service.create(data("Denied"),"deny")));
        status(403,()->as(m,()->service.list(filter(null,50,null))));
        assertThat(count("select count(*) from opportunities")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='OPPORTUNITY' and outcome='DENIED'")).isEqualTo(3);
    }
    @Test void createAndIdempotentReplayPersistInitialHistory(){
        Session s=signIn(seller);
        stagesAllowed=false;status(403,()->as(s,()->service.create(data("Denied stage"),"deny")));
        stagesAllowed=true;
        var first=as(s,()->service.create(data("First"),"first"));
        assertThat(as(s,()->service.create(data("First"),"first"))).isEqualTo(first);
        status(409,()->as(s,()->service.create(data("Different"),"first")));
        UUID id=id(first);var v=as(s,()->service.get(id));
        assertThat(v.assigneeId()).isEqualTo(seller);assertThat(v.teamId()).isEqualTo(teamA);assertThat(v.estimatedValue()).isEqualByComparingTo("1250.50");
        assertThat(v.expectedCloseDate()).isEqualTo(LocalDate.parse("2027-01-15"));assertThat(v.nextActionDate()).isEqualTo(LocalDate.parse("2026-12-01"));
        assertThat(v.outcome()).isEqualTo(Outcome.OPEN);assertThat(v.version()).isZero();
        var history=as(s,()->service.history(id,50,null)).items();assertThat(history).hasSize(1);assertThat(history.getFirst().fromStage()).isNull();assertThat(history.getFirst().toStage()).isEqualTo("A");
        assertThat(count("select count(*) from opportunities")).isEqualTo(1);assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
    }
    @Test void scopedSearchFiltersAndCursorBinding(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider),sup=signIn(supervisor),m=signIn(master);
        UUID a=create(s,"Alpha","a"),b=create(s,"Beta","b"),c=create(p,"Peer","c"),d=create(o,"Other","d");
        var page=as(s,()->service.list(filter(null,1,null)));var rest=as(s,()->service.list(filter(null,1,page.nextCursor())));
        assertThat(List.of(page.items().getFirst().id(),rest.items().getFirst().id())).containsExactlyInAnyOrder(a,b);
        status(400,()->as(p,()->service.list(filter(null,1,page.nextCursor()))));
        status(400,()->as(s,()->service.list(filter("changed",1,page.nextCursor()))));
        assertThat(as(sup,()->service.list(filter(null,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(a,b,c);
        assertThat(as(m,()->service.list(filter(null,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(a,b,c,d);
        assertThat(as(s,()->service.list(new Filter("ALPHA","A",Outcome.OPEN,50,null))).items()).extracting(View::id).containsExactly(a);
        assertThat(as(s,()->service.list(filter("%",50,null))).items()).isEmpty();
        status(404,()->as(sup,()->service.get(d)));
    }
    @Test void assignmentRequiresExplicitEligibleSellerAndSameTeam(){
        Session s=signIn(seller),sup=signIn(supervisor),p=signIn(peer);
        UUID id=create(s,"Manual","create");
        status(403,()->as(s,()->service.assign(id,new Assign(0,peer),"no")));
        status(404,()->as(sup,()->service.assign(id,new Assign(0,outsider),"outside")));
        j.update("update seller_profiles set active=false where user_id=?",peer);
        status(404,()->as(sup,()->service.assign(id,new Assign(0,peer),"inactive")));
        j.update("update seller_profiles set active=true where user_id=?",peer);
        destinationAllowed=false;status(404,()->as(sup,()->service.assign(id,new Assign(0,peer),"policy")));
        destinationAllowed=true;
        var receipt=as(sup,()->service.assign(id,new Assign(0,peer),"assign"));
        assertThat(as(sup,()->service.assign(id,new Assign(0,peer),"assign"))).isEqualTo(receipt);
        assertThat(as(p,()->service.get(id)).assigneeId()).isEqualTo(peer);
        status(404,()->as(s,()->service.get(id)));
        status(404,()->as(s,()->service.create(data("Manual"),"create")));
    }
    @Test void transitionsAndOutcomesRequirePolicyAndHistory(){
        Session s=signIn(seller);UUID id=create(s,"Stages","create");
        status(403,()->as(s,()->service.move(id,new Move(0,"A","B"),"move")));
        transitionAllowed=true;
        status(403,()->as(s,()->service.move(id,new Move(0,"A","C"),"skip")));
        status(409,()->as(s,()->service.move(id,new Move(0,"B","C"),"wrong-from")));
        var moved=as(s,()->service.move(id,new Move(0,"A","B"),"move"));
        assertThat(as(s,()->service.move(id,new Move(0,"A","B"),"move"))).isEqualTo(moved);
        status(403,()->as(s,()->service.close(id,new Close(1,"B",Outcome.LOST,"TEST_LOSS"),"close")));
        closeAllowed=true;
        status(403,()->as(s,()->service.close(id,new Close(1,"B",Outcome.LOST,"UNKNOWN"),"unknown")));
        var closed=as(s,()->service.close(id,new Close(1,"B",Outcome.LOST,"TEST_LOSS"),"close"));
        assertThat(as(s,()->service.close(id,new Close(1,"B",Outcome.LOST,"TEST_LOSS"),"close"))).isEqualTo(closed);
        var v=as(s,()->service.get(id));assertThat(v.outcome()).isEqualTo(Outcome.LOST);assertThat(v.lossReason()).isEqualTo("TEST_LOSS");assertThat(v.closedAt()).isNotNull();
        status(409,()->as(s,()->service.patch(id,new Patch(2,Map.of("title","Closed")),"edit")));
        status(409,()->as(s,()->service.close(id,new Close(2,"B",Outcome.WON,null),"reclose")));
        var h=as(s,()->service.history(id,50,null)).items();assertThat(h).extracting(Movement::version).containsExactly(0L,1L,2L);
        assertThat(h.getLast().toOutcome()).isEqualTo(Outcome.LOST);
        UUID lost=create(s,"Without reason","no-reason");as(s,()->service.move(lost,new Move(0,"A","B"),"move"));as(s,()->service.close(lost,new Close(1,"B",Outcome.LOST,null),"lost"));var optional=as(s,()->service.get(lost));assertThat(optional.lossReason()).isNull();assertThat(optional.stage()).isEqualTo("B");assertThat(optional.outcome()).isEqualTo(Outcome.LOST);assertThat(as(s,()->service.history(lost,50,null)).items().getLast().lossReason()).isNull();
        UUID won=create(s,"Won","won");as(s,()->service.move(won,new Move(0,"A","B"),"move"));as(s,()->service.close(won,new Close(1,"B",Outcome.WON,null),"won"));
        assertThat(as(s,()->service.list(new Filter(null,"B",Outcome.WON,50,null))).items()).extracting(View::id).containsExactly(won);
    }
    @Test void stageDataRequirementsAndOptimisticUpdate(){
        Session s=signIn(seller);UUID id=create(s,"Before","create");
        Map<String,Object> clear=new HashMap<>();clear.put("estimatedValue",null);
        as(s,()->service.patch(id,new Patch(0,clear),"clear"));transitionAllowed=true;
        status(403,()->as(s,()->service.move(id,new Move(1,"A","B"),"missing-value")));
        Patch p=new Patch(1,Map.of("title","After","estimatedValue","200.25"));
        var first=as(s,()->service.patch(id,p,"patch"));assertThat(as(s,()->service.patch(id,p,"patch"))).isEqualTo(first);
        status(409,()->as(s,()->service.patch(id,p,"new")));
        status(409,()->as(s,()->service.patch(id,new Patch(1,Map.of("title","Other")),"patch")));
        as(s,()->service.move(id,new Move(2,"A","B"),"move"));
        status(403,()->as(s,()->service.patch(id,new Patch(3,clear),"clear-now")));
        approved.remove(UPDATE);status(403,()->as(s,()->service.patch(id,p,"patch")));
        assertThat(as(s,()->service.get(id)).estimatedValue()).isEqualByComparingTo("200.25");
    }
    @Test void linksRequireSeparatePolicyAndScopedConsistentReferences(){
        Session s=signIn(seller);UUID id=create(s,"Linked","create");
        UUID own=customer(seller,teamA,true),other=customer(peer,teamA,true),inactive=customer(seller,teamA,false),different=customer(seller,teamA,true);
        UUID ownLead=lead(seller,teamA,own),unassigned=lead(null,teamA,null),peerLead=lead(peer,teamA,other);
        status(404,()->as(s,()->service.links(id,new Links(0,own,ownLead),"no-grant")));
        referencesAllowed.addAll(Set.of(CUSTOMER,LEAD));
        for(UUID hidden:List.of(other,inactive,UUID.randomUUID()))status(404,()->as(s,()->service.links(id,new Links(0,hidden,null),"hidden")));
        for(UUID hidden:List.of(unassigned,peerLead,UUID.randomUUID()))status(404,()->as(s,()->service.links(id,new Links(0,null,hidden),"hidden-lead")));
        status(404,()->as(s,()->service.links(id,new Links(0,different,ownLead),"inconsistent")));
        var receipt=as(s,()->service.links(id,new Links(0,own,ownLead),"link"));
        assertThat(receipt.json()).doesNotContain(own.toString(),ownLead.toString());
        assertThat(as(s,()->service.get(id)).customerId()).isEqualTo(own);assertThat(as(s,()->service.get(id)).leadId()).isEqualTo(ownLead);
        referencesAllowed.clear();assertThat(as(s,()->service.get(id)).customerId()).isNull();assertThat(as(s,()->service.get(id)).leadId()).isNull();
        status(404,()->as(s,()->service.links(id,new Links(0,own,ownLead),"link")));
        as(s,()->service.links(id,new Links(1,null,null),"unlink"));
        assertThat(as(s,()->service.get(id)).customerId()).isNull();
    }
    @Test void noCrossPortfolioHistoryOrMutation(){
        Session s=signIn(seller),p=signIn(peer);UUID id=create(s,"Private","create"),peerId=create(p,"Peer","peer");
        status(404,()->as(p,()->service.get(id)));status(404,()->as(p,()->service.patch(id,new Patch(0,Map.of("title","No")),"patch")));
        status(404,()->as(p,()->service.history(id,10,null)));status(404,()->as(p,()->service.move(id,new Move(0,"A","B"),"move")));
        transitionAllowed=true;as(s,()->service.move(id,new Move(0,"A","B"),"move"));
        var h=as(s,()->service.history(id,1,null));assertThat(h.nextCursor()).isNotNull();
        status(400,()->as(p,()->service.history(peerId,1,h.nextCursor())));
        assertThat(as(s,()->service.history(id,1,h.nextCursor())).items()).extracting(Movement::version).containsExactly(1L);
        assertThat(count("select count(*) from audit_events where target_type='OPPORTUNITY' and outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void auditFailureRollsBackHistoryReceiptAndSessionRevocation(){
        Session s=signIn(seller);UUID id=create(s,"Rollback","create");transitionAllowed=true;
        audit.fail.set(true);status(503,()->as(s,()->service.move(id,new Move(0,"A","B"),"rollback")));
        assertThat(count("select count(*) from opportunities where id=? and version=0 and stage='A'",id)).isEqualTo(1);
        assertThat(count("select count(*) from opportunity_stage_history")).isEqualTo(1);assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where target_type='OPPORTUNITY' and outcome='FAILURE'")).isEqualTo(1);
        as(s,()->service.move(id,new Move(0,"A","B"),"rollback"));auth.logout(s.token());
        status(401,()->as(s,()->service.get(id)));
    }
    @Test void concurrentUpdatesAndRetryPersistSingleEffect() throws Exception {
        Session s=signIn(seller);UUID id=create(s,"Concurrent","create");transitionAllowed=true;
        try(var pool=Executors.newFixedThreadPool(2)){
            var go=new CountDownLatch(1);
            java.util.function.Function<String,Callable<Integer>> move=k->()->{go.await();try{as(s,()->service.move(id,new Move(0,"A","B"),k));return 200;}catch(IdentityException e){return e.status();}};
            var a=pool.submit(move.apply("one"));var b=pool.submit(move.apply("two"));go.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(count("select count(*) from opportunities where id=? and version=1",id)).isEqualTo(1);
        assertThat(count("select count(*) from opportunity_stage_history")).isEqualTo(2);
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(2);
    }
    @Test void httpControllerRealSessionAndCsrf() throws Exception {
        Session s=signIn(seller);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new OpportunityController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());
        var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("title","Private HTTP","stage","A","estimatedValue","12.34"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/opportunities").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","http").contentType("application/json").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var good=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/opportunities").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(body);
        var result=mvc.perform(good).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        UUID id=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/opportunities/"+id).cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/opportunities/"+id+"/history").cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }
}

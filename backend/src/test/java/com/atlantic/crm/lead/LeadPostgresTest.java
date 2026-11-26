package com.atlantic.crm.lead;

import com.atlantic.crm.auth.*;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.security.filter.*;
import com.atlantic.crm.shared.ApiProblems;
import jakarta.servlet.http.Cookie;
import java.net.URI;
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
import static com.atlantic.crm.lead.LeadModel.*;
import static com.atlantic.crm.lead.LeadService.*;

@Testcontainers
class LeadPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("lead_a113_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A113-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(READ,CREATE,UPDATE,QUEUE,ASSIGN,CLAIM,CLASSIFY,STATE,LINK,CUSTOMER);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    LeadService service;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    LeadTestDatabase.Audit audit;
    Set<String> approved;
    boolean queueAllowed,destinationAllowed,transitionAllowed,customerApproved;
    Set<String> classifications;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/lead_a113_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);LeadTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate leads,seller_profiles,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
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
        audit=new LeadTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);queueAllowed=true;destinationAllowed=true;transitionAllowed=false;customerApproved=false;classifications=new HashSet<>();
        service=new LeadService(new JdbcLeadRepository(j),sessions,policy(),
            new LeadTestDatabase.Receipts(j),audit,new IdentityCursor(key()),JSON,CLOCK,manager);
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
    LeadPolicy policy(){return new LeadPolicy(){
        public boolean approved(String r,String c,Scope s){return approved.contains(c);}
        public boolean queueEligible(UUID a,String r,UUID t){return queueAllowed;}
        public boolean assigneeEligible(UUID a,UUID d,UUID t){return destinationAllowed;}
        public boolean classificationApproved(String r,String c){return c==null||classifications.contains(c);}
        public boolean transitionApproved(String r,State from,State to){return transitionAllowed;}
        public boolean customerReadApproved(String r,Scope s){return customerApproved;}
    };}
    static Create data(String name){return new Create(name,"(37) 99999-1234","lead@example.test","Drone","Manual");}
    static UUID id(IdentityPorts.Receipt r){return UUID.fromString(JSON.readTree(r.json()).get("id").asText());}
    UUID create(Session s,String name,String key){return as(s,()->id(service.create(data(name),key)));}
    UUID assigned(Session s,String name,String key){UUID id=create(s,name,key);as(s,()->service.claim(id,new Claim(0),key+"-claim"));return id;}
    static Filter filter(String q,int limit,String cursor){return new Filter(q,null,null,limit,cursor);}
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    UUID customer(UUID owner,UUID team,boolean active){
        UUID id=UUID.randomUUID();j.update("insert into customers(id,kind,name,email,active,owner_user_id,team_id,version,created_at,updated_at) values(?,'PERSON','Synthetic',?,?,?, ?,0,now(),now())",id,id+"@example.test",active,owner,team);return id;
    }
    @Test void defaultDenyEvenMasterAndAnonymous(){
        status(401,()->service.list(filter(null,50,null)));
        Session m=signIn(master);approved.clear();
        status(403,()->as(m,()->service.create(data("Denied"),"deny")));
        status(403,()->as(m,()->service.queue(new QueueFilter(50,null))));
        assertThat(count("select count(*) from leads")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='LEAD' and outcome='DENIED'")).isEqualTo(3);
    }
    @Test void queueIsMetadataOnlyAndTeamScoped(){
        Session s=signIn(seller),o=signIn(outsider),sup=signIn(supervisor);
        UUID one=create(s,"Secret One","one"),two=create(s,"Secret Two","two");create(o,"Other team","other");
        var page=as(sup,()->service.queue(new QueueFilter(1,null)));
        assertThat(page.items()).hasSize(1);assertThat(page.nextCursor()).isNotNull();
        assertThat(JSON.writeValueAsString(page)).doesNotContain("Secret","phone","email","interest","classification","customerId");
        var rest=as(sup,()->service.queue(new QueueFilter(1,page.nextCursor())));
        assertThat(List.of(page.items().getFirst().id(),rest.items().getFirst().id())).containsExactlyInAnyOrder(one,two);
        status(400,()->as(s,()->service.queue(new QueueFilter(1,page.nextCursor()))));
        status(404,()->as(sup,()->service.get(one)));
        assertThat(as(sup,()->service.list(filter(null,50,null))).items()).isEmpty();
        queueAllowed=false;status(403,()->as(sup,()->service.queue(new QueueFilter(50,null))));
    }
    @Test void claimAndAssignmentAreManualAndDestinationEligible(){
        Session s=signIn(seller),sup=signIn(supervisor),p=signIn(peer),o=signIn(outsider);
        UUID id=create(s,"Manual","create");
        status(403,()->as(s,()->service.assign(id,new Assign(0,peer),"no")));
        status(404,()->as(o,()->service.claim(id,new Claim(0),"foreign")));
        status(404,()->as(sup,()->service.assign(id,new Assign(0,outsider),"foreign")));
        j.update("update seller_profiles set active=false where user_id=?",peer);
        status(404,()->as(sup,()->service.assign(id,new Assign(0,peer),"inactive")));
        j.update("update seller_profiles set active=true where user_id=?",peer);
        destinationAllowed=false;status(404,()->as(sup,()->service.assign(id,new Assign(0,peer),"policy")));
        destinationAllowed=true;
        var first=as(sup,()->service.assign(id,new Assign(0,peer),"assign"));
        assertThat(as(sup,()->service.assign(id,new Assign(0,peer),"assign"))).isEqualTo(first);
        var v=as(p,()->service.get(id));assertThat(v.assigneeId()).isEqualTo(peer);assertThat(v.state()).isEqualTo(State.WAITING);
        status(404,()->as(s,()->service.get(id)));status(404,()->as(s,()->service.claim(id,new Claim(0),"claimed")));
        status(409,()->as(sup,()->service.assign(id,new Assign(1,seller),"redistribute")));
        assertThat(as(sup,()->service.queue(new QueueFilter(50,null))).items()).isEmpty();
    }
    @Test void scopedSearchFiltersAndCursors(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider),sup=signIn(supervisor),m=signIn(master);
        UUID a=assigned(s,"Alpha","a"),b=assigned(s,"Beta","b"),c=assigned(p,"Peer","c"),d=assigned(o,"Other","d");
        var page=as(s,()->service.list(filter(null,1,null)));var rest=as(s,()->service.list(filter(null,1,page.nextCursor())));
        assertThat(List.of(page.items().getFirst().id(),rest.items().getFirst().id())).containsExactlyInAnyOrder(a,b);
        status(400,()->as(p,()->service.list(filter(null,1,page.nextCursor()))));
        status(400,()->as(s,()->service.list(filter("changed",1,page.nextCursor()))));
        assertThat(as(sup,()->service.list(filter(null,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(a,b,c);
        assertThat(as(m,()->service.list(filter(null,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(a,b,c,d);
        assertThat(as(s,()->service.list(filter("ALPHA",50,null))).items()).extracting(View::id).containsExactly(a);
        assertThat(as(s,()->service.list(filter("%",50,null))).items()).isEmpty();
    }
    @Test void stateClassificationAndVersionArePolicyGated(){
        Session s=signIn(seller);UUID id=assigned(s,"States","create");
        status(403,()->as(s,()->service.classify(id,new Classify(1,"UNAPPROVED"),"class")));
        status(403,()->as(s,()->service.state(id,new ChangeState(1,State.IN_PROGRESS),"start")));
        classifications.add("SYNTHETIC");transitionAllowed=true;
        as(s,()->service.classify(id,new Classify(1,"SYNTHETIC"),"class"));
        status(409,()->as(s,()->service.state(id,new ChangeState(2,State.FINISHED),"skip")));
        var started=as(s,()->service.state(id,new ChangeState(2,State.IN_PROGRESS),"start"));
        assertThat(as(s,()->service.state(id,new ChangeState(2,State.IN_PROGRESS),"start"))).isEqualTo(started);
        assertThat(as(s,()->service.list(new Filter(null,State.IN_PROGRESS,"SYNTHETIC",50,null))).items()).extracting(View::id).containsExactly(id);
        as(s,()->service.state(id,new ChangeState(3,State.FINISHED),"finish"));
        status(409,()->as(s,()->service.patch(id,new Patch(4,Map.of("name","Closed")),"edit")));
        status(409,()->as(s,()->service.state(id,new ChangeState(4,State.WAITING),"reopen")));
        assertThat(as(s,()->service.get(id)).state()).isEqualTo(State.FINISHED);
    }
    @Test void updateReplayAndRevokedCapability(){
        Session s=signIn(seller);UUID id=assigned(s,"Before","create");
        Patch p=new Patch(1,Map.of("name","After","phone","+55 37 99999-1234"));
        var first=as(s,()->service.patch(id,p,"patch"));assertThat(as(s,()->service.patch(id,p,"patch"))).isEqualTo(first);
        status(409,()->as(s,()->service.patch(id,p,"new")));
        status(409,()->as(s,()->service.patch(id,new Patch(1,Map.of("name","Other")),"patch")));
        approved.remove(UPDATE);status(403,()->as(s,()->service.patch(id,p,"patch")));
        var view=as(s,()->service.get(id));assertThat(view.name()).isEqualTo("After");assertThat(view.phone()).isEqualTo("+5537999991234");assertThat(view.version()).isEqualTo(2);
    }
    @Test void customerLinkRequiresSeparateCurrentPermissionAndSameOwnerTeam(){
        Session s=signIn(seller);UUID id=assigned(s,"Customer Link","create");
        UUID own=customer(seller,teamA,true),other=customer(peer,teamA,true),foreign=customer(seller,teamB,true),inactive=customer(seller,teamA,false);
        status(404,()->as(s,()->service.link(id,new Link(1,own),"no-grant")));
        customerApproved=true;
        for(UUID hidden:List.of(other,foreign,inactive,UUID.randomUUID()))status(404,()->as(s,()->service.link(id,new Link(1,hidden),"hidden")));
        var receipt=as(s,()->service.link(id,new Link(1,own),"link"));
        assertThat(receipt.json()).doesNotContain(own.toString());
        assertThat(as(s,()->service.get(id)).customerId()).isEqualTo(own);
        customerApproved=false;assertThat(as(s,()->service.get(id)).customerId()).isNull();
        status(404,()->as(s,()->service.link(id,new Link(1,own),"link")));
        as(s,()->service.link(id,new Link(2,null),"unlink"));
        assertThat(as(s,()->service.get(id)).customerId()).isNull();
    }
    @Test void bolaAndReplayAfterAssignmentLoss(){
        Session s=signIn(seller),p=signIn(peer);UUID id=assigned(s,"Private","create");
        status(404,()->as(p,()->service.get(id)));status(404,()->as(p,()->service.patch(id,new Patch(1,Map.of("name","No")),"patch")));
        status(404,()->as(p,()->service.classify(id,new Classify(1,"Secret"),"class")));
        status(404,()->as(p,()->service.link(id,new Link(1,null),"link")));
        j.update("update leads set assignee_id=? where id=?",peer,id);
        status(404,()->as(s,()->service.create(data("Private"),"create")));
        status(404,()->as(s,()->service.claim(id,new Claim(0),"create-claim")));
        assertThat(count("select count(*) from audit_events where target_type='LEAD' and outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void auditFailureRollsBackAndRevokedSessionCannotRead(){
        Session s=signIn(seller);audit.fail.set(true);
        status(503,()->as(s,()->service.create(data("Rollback"),"rollback")));
        assertThat(count("select count(*) from leads")).isZero();assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='LEAD' and outcome='FAILURE'")).isEqualTo(1);
        UUID id=assigned(s,"Retry","retry");auth.logout(s.token());
        status(401,()->as(s,()->service.get(id)));
    }
    @Test void concurrentClaimAndReplayPersistSingleEffect() throws Exception {
        Session s=signIn(seller),p=signIn(peer);UUID id=create(s,"Concurrent","create");
        try(var pool=Executors.newFixedThreadPool(2)){
            var go=new CountDownLatch(1);
            java.util.function.Function<Session,Callable<Integer>> claim=actor->()->{go.await();try{as(actor,()->service.claim(id,new Claim(0),"claim"));return 200;}catch(IdentityException e){return e.status();}};
            var a=pool.submit(claim.apply(s));var b=pool.submit(claim.apply(p));go.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,404);
        }
        assertThat(count("select count(*) from leads where id=? and version=1",id)).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where target_type='LEAD' and outcome='SUCCESS'")).isEqualTo(2);
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(2);
    }
    @Test void httpControllerRealSessionCsrfAndStrictQueue() throws Exception {
        Session s=signIn(seller);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new LeadController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());
        var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("name","Private HTTP","phone","+5537999991234"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/leads").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","http").contentType("application/json").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var good=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/leads").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(body);
        var result=mvc.perform(good).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        UUID id=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        var queue=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/leads/queue").cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        assertThat(queue.getResponse().getContentAsString()).doesNotContain("Private HTTP","phone","email");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/leads/"+id).cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/leads/"+id+"/claim").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","claim").contentType("application/json").content("{\"expectedVersion\":0}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/leads/"+id).cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }
}

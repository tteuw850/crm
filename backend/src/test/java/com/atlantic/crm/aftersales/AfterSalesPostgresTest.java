package com.atlantic.crm.aftersales;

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
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
import static com.atlantic.crm.aftersales.AfterSalesService.*;

@Testcontainers
class AfterSalesPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("aftersales_a121_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A121-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(READ,CREATE,UPDATE,ASSIGN,STATE,TRACK,HISTORY,SALE,CUSTOMER);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    AfterSalesService service;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    AfterSalesTestDatabase.Audit audit;
    Set<String> approved;
    boolean creationAllowed,editAllowed,destinationAllowed,transitionAllowed,assignmentAllowed,trackingAllowed;
    Set<String> referenceApproved;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/aftersales_a121_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);AfterSalesTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate aftersales_history,aftersales_cases,synthetic_sales,leads,seller_profiles,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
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
        audit=new AfterSalesTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);creationAllowed=true;editAllowed=true;destinationAllowed=true;transitionAllowed=true;assignmentAllowed=true;trackingAllowed=true;referenceApproved=new HashSet<>(Set.of(SALE,CUSTOMER));
        service=new AfterSalesService(new JdbcAfterSalesRepository(j),sessions,policy(),saleReference(),
            new AfterSalesTestDatabase.Receipts(j),audit,new IdentityCursor(key()),JSON,CLOCK,manager);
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
    AfterSalesPolicy policy(){return new AfterSalesPolicy(){
        public boolean approved(String r,String c,Scope s){return approved.contains(c);}
        public boolean referenceReadApproved(String r,String c,Scope s){return referenceApproved.contains(c);}
        public boolean assigneeEligible(UUID a,UUID d,UUID t){return destinationAllowed;}
        public boolean creationApproved(String r,Create c){return creationAllowed;}
        public boolean editApproved(String r,View v,String title){return editAllowed;}
        public boolean transitionApproved(String r,View v,State next){return transitionAllowed;}
        public boolean assignmentApproved(String r,View v,UUID next){return assignmentAllowed;}
        public boolean trackingApproved(String r,View v,Tracking t){return trackingAllowed;}
    };}
    SaleReference saleReference(){return (q,lock)->{
        AfterSalesTestDatabase.tx(j);
        if(q.scope()!=Scope.GLOBAL&&!Objects.equals(q.actorTeam(),q.teamId()))return false;
        if(q.scope()==Scope.OWN&&!q.actor().equals(q.ownerId()))return false;
        return j.queryForList("select id from synthetic_sales where id=? and customer_id=? and owner_id=? and team_id=? and confirmed=true and order_reference is not distinct from ?"+(lock?" for update":""),UUID.class,q.saleId(),q.customerId(),q.ownerId(),q.teamId(),q.orderReference()).size()==1;
    };}
    record Sale(UUID id,UUID customer,UUID owner,UUID team,String order){}
    Sale sale(UUID owner,UUID team,String order,boolean confirmed){
        UUID customer=UUID.randomUUID(),id=UUID.randomUUID();
        j.update("insert into customers(id,kind,name,email,active,owner_user_id,team_id,version,created_at,updated_at) values(?,'PERSON','Synthetic',?,true,?,?,0,now(),now())",customer,customer+"@example.test",owner,team);
        j.update("insert into synthetic_sales values(?,?,?,?,?,?)",id,customer,owner,team,order,confirmed);
        return new Sale(id,customer,owner,team,order);
    }
    Create data(Sale s,String title){return new Create(s.id(),s.customer(),s.owner(),null,s.order(),title);}
    static UUID id(IdentityPorts.Receipt r){return UUID.fromString(JSON.readTree(r.json()).get("id").asText());}
    UUID create(Session s,Sale sale,String title,String key){return as(s,()->id(service.create(data(sale,title),key)));}
    static Filter filter(String q,int limit,String cursor){return new Filter(q,null,null,limit,cursor);}
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    @Test void defaultDenyIncludingMasterAndAnonymous(){
        status(401,()->service.list(filter(null,50,null)));Session m=signIn(master);Sale x=sale(seller,teamA,"ORDER",true);approved.clear();
        status(403,()->as(m,()->service.create(data(x,"Denied"),"no")));status(403,()->as(m,()->service.list(filter(null,50,null))));
        assertThat(count("select count(*) from aftersales_cases")).isZero();
    }
    @Test void confirmedSaleCustomerAndOrderRequired(){
        Session s=signIn(seller);Sale x=sale(seller,teamA,"ORDER",true),unconfirmed=sale(seller,teamA,"ORDER2",false),outside=sale(outsider,teamB,"ORDER3",true);
        status(404,()->as(s,()->service.create(data(unconfirmed,"No"),"no")));
        status(404,()->as(s,()->service.create(new Create(x.id(),unconfirmed.customer(),seller,null,x.order(),"Mismatch"),"mismatch")));
        status(404,()->as(s,()->service.create(new Create(x.id(),x.customer(),seller,null,"WRONG","Mismatch"),"order")));
        status(404,()->as(s,()->service.create(new Create(outside.id(),outside.customer(),seller,null,outside.order(),"Outside"),"outside")));
        referenceApproved.remove(SALE);status(404,()->as(s,()->service.create(data(x,"No"),"ref")));referenceApproved.add(SALE);
        creationAllowed=false;status(403,()->as(s,()->service.create(data(x,"No"),"policy")));creationAllowed=true;
        UUID id=create(s,x,"Approved","yes");var v=as(s,()->service.get(id));assertThat(v.saleId()).isEqualTo(x.id());assertThat(v.customerId()).isEqualTo(x.customer());assertThat(v.state()).isEqualTo(State.PENDING);
        assertThat(v.responsibleId()).isEqualTo(seller);assertThat(v.version()).isZero();
    }
    @Test void createReplayAndReferenceRevocation(){
        Session s=signIn(seller);Sale x=sale(seller,teamA,"ORDER",true);Create c=data(x,"Case");var r=as(s,()->service.create(c,"one"));
        assertThat(as(s,()->service.create(c,"one"))).isEqualTo(r);assertThat(r.json()).doesNotContain(x.id().toString(),x.customer().toString(),"Case","ORDER");
        status(409,()->as(s,()->service.create(data(x,"Other"),"one")));
        j.update("update synthetic_sales set confirmed=false where id=?",x.id());status(404,()->as(s,()->service.create(c,"one")));status(404,()->as(s,()->service.get(id(r))));
        assertThat(as(s,()->service.list(filter(null,50,null))).items()).isEmpty();
        assertThat(count("select count(*) from aftersales_history")).isEqualTo(1);
    }
    @Test void editVersionAndHistory(){
        Session s=signIn(seller);UUID id=create(s,sale(seller,teamA,"ORDER",true),"Original","one");Patch p=new Patch(0,"Edited");
        editAllowed=false;status(403,()->as(s,()->service.patch(id,p,"edit")));editAllowed=true;
        var r=as(s,()->service.patch(id,p,"edit"));assertThat(as(s,()->service.patch(id,p,"edit"))).isEqualTo(r);
        status(409,()->as(s,()->service.patch(id,p,"stale")));assertThat(as(s,()->service.get(id)).title()).isEqualTo("Edited");
        var h=as(s,()->service.history(id,10,null));assertThat(h.items()).extracting(History::version).containsExactly(0L,1L);
        assertThat(h.items()).extracting(History::action).containsExactly("CREATE","UPDATE");
    }
    @Test void stateTransitionsRequireExplicitPolicyAndExpectedState(){
        Session s=signIn(seller);UUID id=create(s,sale(seller,teamA,"ORDER",true),"State","one");
        var n=new ChangeState(0,State.PENDING,State.IN_PROGRESS);transitionAllowed=false;status(403,()->as(s,()->service.state(id,n,"state")));transitionAllowed=true;
        var r=as(s,()->service.state(id,n,"state"));assertThat(as(s,()->service.state(id,n,"state"))).isEqualTo(r);
        status(409,()->as(s,()->service.state(id,new ChangeState(1,State.PENDING,State.COMPLETED),"wrong")));
        as(s,()->service.state(id,new ChangeState(1,State.IN_PROGRESS,State.COMPLETED),"done"));
        transitionAllowed=false;status(403,()->as(s,()->service.state(id,new ChangeState(2,State.COMPLETED,State.PENDING),"reopen")));
        assertThat(as(s,()->service.get(id)).state()).isEqualTo(State.COMPLETED);
    }
    @Test void assignmentSameTeamDoesNotGrantPortfolioRead(){
        Session s=signIn(seller),p=signIn(peer),sup=signIn(supervisor);Sale x=sale(seller,teamA,"ORDER",true);
        approved.remove(ASSIGN);status(403,()->as(sup,()->service.create(data(x,"Assigned"),"no")));approved.add(ASSIGN);
        UUID id=create(sup,x,"Assigned","yes");
        status(404,()->as(sup,()->service.assign(id,new Assign(0,outsider),"outside")));
        assignmentAllowed=false;status(403,()->as(sup,()->service.assign(id,new Assign(0,peer),"no")));assignmentAllowed=true;
        destinationAllowed=false;status(404,()->as(sup,()->service.assign(id,new Assign(0,peer),"ineligible")));destinationAllowed=true;
        as(sup,()->service.assign(id,new Assign(0,peer),"assign"));assertThat(as(s,()->service.get(id)).responsibleId()).isEqualTo(peer);
        status(404,()->as(p,()->service.get(id)));assertThat(as(sup,()->service.list(new Filter(null,null,peer,50,null))).items()).hasSize(1);
    }
    @Test void manualTrackingAndHistoryNoCarrierCalls(){
        Session s=signIn(seller);UUID id=create(s,sale(seller,teamA,"ORDER",true),"Tracking","one");
        Track t=new Track(0,new Tracking("Synthetic carrier","SYNTHETIC-CODE","MANUAL_UPDATE"));trackingAllowed=false;status(403,()->as(s,()->service.track(id,t,"track")));trackingAllowed=true;
        var r=as(s,()->service.track(id,t,"track"));assertThat(as(s,()->service.track(id,t,"track"))).isEqualTo(r);
        assertThat(as(s,()->service.get(id)).tracking()).isEqualTo(t.tracking());assertThat(as(s,()->service.get(id)).state()).isEqualTo(State.PENDING);
        var h=as(s,()->service.history(id,10,null));assertThat(h.items().getLast().trackingStatus()).isEqualTo("MANUAL_UPDATE");
        assertThat(JSON.writeValueAsString(h)).doesNotContain("SYNTHETIC-CODE");
        as(s,()->service.track(id,new Track(1,new Tracking(null,null,null)),"clear"));assertThat(as(s,()->service.get(id)).tracking()).isEqualTo(new Tracking(null,null,null));
        UUID noOrder=create(s,sale(seller,teamA,null,true),"No order","no-order");status(409,()->as(s,()->service.track(noOrder,t,"no-track")));
    }
    @Test void filtersPaginationAndHiddenReferences(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider),sup=signIn(supervisor);
        Sale a=sale(seller,teamA,"A",true),b=sale(seller,teamA,"B",true),hidden=sale(seller,teamA,"H",true);
        create(s,a,"Alpha A","a");create(s,b,"Alpha B","b");create(s,hidden,"Alpha H","h");create(p,sale(peer,teamA,"P",true),"Alpha Peer","p");create(o,sale(outsider,teamB,"O",true),"Alpha Outside","o");
        j.update("update synthetic_sales set confirmed=false where id=?",hidden.id());
        var f=new Filter("ALPHA",State.PENDING,seller,1,null);var first=as(s,()->service.list(f));assertThat(first.items()).hasSize(1);assertThat(first.nextCursor()).isNotNull();
        var second=as(s,()->service.list(new Filter("ALPHA",State.PENDING,seller,1,first.nextCursor())));assertThat(second.items()).hasSize(1);assertThat(second.nextCursor()).isNull();
        status(400,()->as(p,()->service.list(new Filter("ALPHA",State.PENDING,seller,1,first.nextCursor()))));
        assertThat(as(sup,()->service.list(filter("Alpha",50,null))).items()).hasSize(3);
    }
    @Test void noCrossPortfolioAccessOrHistory(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider);UUID id=create(s,sale(seller,teamA,"ORDER",true),"Private","one");
        status(404,()->as(p,()->service.get(id)));status(404,()->as(o,()->service.get(id)));
        status(404,()->as(p,()->service.patch(id,new Patch(0,"No"),"patch")));status(404,()->as(p,()->service.history(id,10,null)));
        assertThat(count("select count(*) from audit_events where target_type='AFTERSALES' and outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void customerLossAndHistoryPermissionDenyReplay(){
        Session s=signIn(seller);Sale x=sale(seller,teamA,"ORDER",true);UUID id=create(s,x,"Case","one");Patch p=new Patch(0,"Updated");as(s,()->service.patch(id,p,"patch"));
        approved.remove(HISTORY);status(403,()->as(s,()->service.history(id,10,null)));approved.add(HISTORY);
        j.update("update customers set active=false where id=?",x.customer());
        status(404,()->as(s,()->service.patch(id,p,"patch")));status(404,()->as(s,()->service.history(id,10,null)));assertThat(as(s,()->service.list(filter(null,50,null))).items()).isEmpty();
    }
    @Test void historyCursorBoundToCaseAndLimit(){
        Session s=signIn(seller);UUID a=create(s,sale(seller,teamA,"A",true),"A","a"),b=create(s,sale(seller,teamA,"B",true),"B","b");
        as(s,()->service.patch(a,new Patch(0,"A2"),"patch"));var first=as(s,()->service.history(a,1,null));assertThat(first.items().getFirst().version()).isZero();
        assertThat(as(s,()->service.history(a,1,first.nextCursor())).items().getFirst().version()).isEqualTo(1);
        status(400,()->as(s,()->service.history(b,1,first.nextCursor())));status(400,()->as(s,()->service.history(a,2,first.nextCursor())));
    }
    @Test void auditFailureRollsBackCaseHistoryAndReceipt(){
        Session s=signIn(seller);UUID id=create(s,sale(seller,teamA,"ORDER",true),"Original","one");audit.fail.set(true);
        status(503,()->as(s,()->service.patch(id,new Patch(0,"Edited"),"patch")));assertThat(as(s,()->service.get(id)).version()).isZero();
        assertThat(count("select count(*) from aftersales_history")).isEqualTo(1);assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where target_type='AFTERSALES' and outcome='FAILURE'")).isEqualTo(1);
        as(s,()->service.patch(id,new Patch(0,"Edited"),"patch"));assertThat(as(s,()->service.get(id)).version()).isEqualTo(1);
    }
    @Test void concurrentDifferentKeysOneVersionWins() throws Exception{
        Session s=signIn(seller);UUID id=create(s,sale(seller,teamA,"ORDER",true),"Concurrent","one");
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);java.util.function.Function<String,Callable<Integer>> f=k->()->{go.await();try{return as(s,()->service.patch(id,new Patch(0,k),k)).status();}catch(IdentityException e){return e.status();}};
            var a=pool.submit(f.apply("a"));var b=pool.submit(f.apply("b"));go.countDown();assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);}
        assertThat(as(s,()->service.get(id)).version()).isEqualTo(1);assertThat(count("select count(*) from aftersales_history")).isEqualTo(2);
    }
    @Test void concurrentSameKeyOneEffect() throws Exception{
        Session s=signIn(seller);UUID id=create(s,sale(seller,teamA,"ORDER",true),"Concurrent","one");
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);Callable<IdentityPorts.Receipt> f=()->{go.await();return as(s,()->service.track(id,new Track(0,new Tracking("Synthetic","CODE","Status")),"same"));};
            var a=pool.submit(f);var b=pool.submit(f);go.countDown();assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(b.get(20,TimeUnit.SECONDS));}
        assertThat(as(s,()->service.get(id)).version()).isEqualTo(1);assertThat(count("select count(*) from aftersales_history")).isEqualTo(2);
    }
    @Test void grantAndSessionRevocation(){
        Session s=signIn(seller);Sale x=sale(seller,teamA,"ORDER",true);Create c=data(x,"Case");as(s,()->service.create(c,"one"));
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",CREATE);
        status(403,()->as(s,()->service.create(c,"one")));auth.logout(s.token());status(401,()->as(s,()->service.list(filter(null,50,null))));
    }
    @Test void httpRealSessionAndCsrf() throws Exception{
        Session s=signIn(seller);Sale x=sale(seller,teamA,"ORDER",true);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new AfterSalesController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("saleId",x.id(),"customerId",x.customer(),"title","Synthetic","orderReference",x.order()));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/aftersales").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","http").contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/aftersales").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        UUID id=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/aftersales/"+id).cookie(cookie)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }
}

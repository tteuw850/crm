package com.atlantic.crm.customer;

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
import static com.atlantic.crm.customer.CustomerDtos.*;
import static com.atlantic.crm.customer.CustomerService.*;

@Testcontainers
class CustomerPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("customer_a109_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A109-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(READ,CREATE,UPDATE,FAVORITE,HISTORY,INACTIVE);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    CustomerService service;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    CustomerTestDatabase.Audit audit;
    Set<String> approved;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/customer_a109_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);CustomerTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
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
        audit=new CustomerTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);approved.remove(INACTIVE);
        service=new CustomerService(new JdbcCustomerRepository(j),sessions,(r,c,s)->approved.contains(c),
            new CustomerTestDatabase.Receipts(j),audit,new IdentityCursor(key()),JSON,CLOCK,manager);
    }
    UUID team(String name){UUID id=UUID.randomUUID();j.update("insert into teams values(?,?,true)",id,name);return id;}
    UUID user(String name,String role,UUID team){
        UUID id=UUID.randomUUID();j.update("insert into users values(?,?,?,?,?,'ACTIVE',0,0)",id,name,name+"@example.test",name+"@example.test",hash);
        j.update("insert into user_roles values(?,?,(select id from roles where code=?),null)",UUID.randomUUID(),id,role);
        j.update("insert into team_members values(?,?,?,null)",UUID.randomUUID(),team,id);return id;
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
    static Create data(String email){return new Create(Kind.PERSON,"Synthetic Customer",email,null,null,"Dores do Indaia","MG");}
    static UUID id(IdentityPorts.Receipt r){return UUID.fromString(JSON.readTree(r.json()).get("id").asText());}
    UUID create(Session s,String email,String key){return as(s,()->id(service.create(data(email),key)));}
    static Filter filter(String q,boolean favorite,int limit,String cursor){return new Filter(q,null,null,null,favorite,false,limit,cursor);}
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    @Test void realSessionRequiredAndNoImplicitCommercialGrants(){
        status(401,()->service.list(filter(null,false,50,null)));
        Session m=signIn(master);approved.clear();
        status(403,()->as(m,()->service.list(filter(null,false,50,null))));
        status(403,()->as(m,()->service.create(data("denied@example.test"),"create")));
        assertThat(count("select count(*) from customers")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='CUSTOMER' and outcome='DENIED'")).isEqualTo(3);
    }
    @Test void normalizedCreateDuplicateAndHistory(){
        Session s=signIn(seller);
        var input=new Create(Kind.PERSON,"  Synthetic Customer "," Person@Example.Test ","(37) 99999-1234","529.982.247-25","Dores do Indaia","mg");
        UUID id=as(s,()->id(service.create(input,"first")));
        View v=as(s,()->service.get(id));
        assertThat(v.email()).isEqualTo("person@example.test");assertThat(v.phone()).isEqualTo("+5537999991234");
        assertThat(v.document()).isEqualTo("52998224725");assertThat(v.ownerUserId()).isEqualTo(seller);assertThat(v.teamId()).isEqualTo(teamA);
        status(409,()->as(s,()->service.create(input,"duplicate")));
        assertThat(count("select count(*) from customers")).isEqualTo(1);
        assertThat(as(s,()->service.history(id,10,null)).items()).hasSize(1);
        assertThat(count("select count(*) from audit_events where target_type='CUSTOMER' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void scopedReadSearchPaginationAndCursorBinding(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider),sup=signIn(supervisor),m=signIn(master);
        UUID one=create(s,"one@example.test","one"),two=create(s,"two@example.test","two");
        UUID peerId=create(p,"peer-data@example.test","peer"),outside=create(o,"outside@example.test","outside");
        var first=as(s,()->service.list(filter("synthetic",false,1,null)));
        assertThat(first.items()).hasSize(1);assertThat(first.nextCursor()).isNotNull();
        var second=as(s,()->service.list(filter("synthetic",false,1,first.nextCursor())));
        assertThat(List.of(first.items().getFirst().id(),second.items().getFirst().id())).containsExactlyInAnyOrder(one,two);
        assertThat(second.nextCursor()).isNull();
        status(400,()->as(p,()->service.list(filter("synthetic",false,1,first.nextCursor()))));
        status(400,()->as(s,()->service.list(filter("different",false,1,first.nextCursor()))));
        assertThat(as(sup,()->service.list(filter(null,false,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(one,two,peerId);
        assertThat(as(m,()->service.list(filter(null,false,50,null))).items()).extracting(View::id).containsExactlyInAnyOrder(one,two,peerId,outside);
        assertThat(as(s,()->service.list(filter("%",false,50,null))).items()).isEmpty();
        var cityFilter=new Filter(null,"DORES DO INDAIA","MG",Kind.PERSON,false,false,50,null);
        assertThat(as(s,()->service.list(cityFilter)).items()).hasSize(2);
    }
    @Test void idorAndCapabilitiesDoNotLeakTargets(){
        Session s=signIn(seller),p=signIn(peer);UUID id=create(s,"protected@example.test","create");
        status(404,()->as(p,()->service.get(id)));status(404,()->as(p,()->service.get(UUID.randomUUID())));
        status(404,()->as(p,()->service.patch(id,new Patch(0,Map.of("name","Forbidden")),"patch")));
        status(404,()->as(p,()->service.favorite(id,new Favorite(0,true),"favorite")));
        status(404,()->as(p,()->service.history(id,10,null)));
        approved.remove(UPDATE);
        status(403,()->as(s,()->service.patch(id,new Patch(0,Map.of("name","Forbidden")),"patch")));
        assertThat(count("select count(*) from customers where version<>0")).isZero();
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void versionedPatchReplayAndClearOptional(){
        Session s=signIn(seller);UUID id=create(s,"patch@example.test","create");
        var p=new Patch(0,Map.of("name","New Name","phone","(37) 99999-1234"));
        var first=as(s,()->service.patch(id,p,"patch"));
        assertThat(as(s,()->service.patch(id,p,"patch"))).isEqualTo(first);
        status(409,()->as(s,()->service.patch(id,p,"stale")));
        status(409,()->as(s,()->service.patch(id,new Patch(0,Map.of("name","Different")),"patch")));
        Map<String,Object> clear=new HashMap<>();clear.put("email",null);
        as(s,()->service.patch(id,new Patch(1,clear),"clear"));
        var current=as(s,()->service.get(id));assertThat(current.version()).isEqualTo(2);assertThat(current.email()).isNull();
        assertThat(current.name()).isEqualTo("New Name");
        var page=as(s,()->service.history(id,2,null));assertThat(page.items()).extracting(History::version).containsExactly(0L,1L);
        assertThat(as(s,()->service.history(id,2,page.nextCursor())).items()).extracting(History::version).containsExactly(2L);
        assertThat(as(s,()->service.history(id,10,null)).items().get(1).changedFields()).containsExactly("name","phone");
    }
    @Test void favoritesArePersonalAndDoNotChangeCustomerVersion(){
        Session s=signIn(seller),sup=signIn(supervisor);UUID id=create(s,"favorite@example.test","create");
        var r=as(s,()->service.favorite(id,new Favorite(0,true),"fav"));
        assertThat(as(s,()->service.favorite(id,new Favorite(0,true),"fav"))).isEqualTo(r);
        assertThat(as(s,()->service.list(filter(null,true,50,null))).items()).extracting(View::id).containsExactly(id);
        assertThat(as(sup,()->service.get(id)).favorite()).isFalse();
        as(sup,()->service.favorite(id,new Favorite(0,true),"fav"));
        as(s,()->service.favorite(id,new Favorite(0,false),"remove"));
        assertThat(as(s,()->service.get(id)).favorite()).isFalse();assertThat(as(sup,()->service.get(id)).favorite()).isTrue();
        assertThat(as(s,()->service.get(id)).version()).isZero();
        assertThat(count("select count(*) from customer_history")).isEqualTo(1);
        assertThat(count("select count(*) from customer_favorites")).isEqualTo(1);
    }
    @Test void inactiveNeedsExplicitPolicyAndExternalAlwaysDenied(){
        Session s=signIn(seller),e=signIn(external);UUID id=create(s,"inactive@example.test","a"),ext=create(e,"external-inactive@example.test","b");
        j.update("update customers set active=false where id in (?,?)",id,ext);
        status(404,()->as(s,()->service.get(id)));
        status(403,()->as(s,()->service.list(new Filter(null,null,null,null,false,true,50,null))));
        approved.add(INACTIVE);
        assertThat(as(s,()->service.get(id)).active()).isFalse();
        assertThat(as(s,()->service.list(new Filter(null,null,null,null,false,true,50,null))).items()).hasSize(1);
        status(404,()->as(e,()->service.get(ext)));
    }
    @Test void capabilityRevokedAndReplayAfterScopeLossDenied(){
        Session s=signIn(seller);var input=data("replay@example.test");UUID id=as(s,()->id(service.create(input,"create")));
        approved.remove(CREATE);status(403,()->as(s,()->service.create(input,"create")));approved.add(CREATE);
        j.update("update customers set owner_user_id=? where id=?",peer,id);
        status(404,()->as(s,()->service.create(input,"create")));
        assertThat(count("select count(*) from customers")).isEqualTo(1);
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code='customer.read')");
        status(403,()->as(s,()->service.list(filter(null,false,50,null))));
    }
    @Test void revokedDisabledAndMultiTeamSessionsDenied(){
        Session s=signIn(seller),p=signIn(peer),m=signIn(master);
        auth.logout(s.token());status(401,()->as(s,()->service.list(filter(null,false,50,null))));
        j.update("update users set status='DISABLED' where id=?",peer);status(401,()->as(p,()->service.list(filter(null,false,50,null))));
        j.update("insert into team_members values(?,?,?,null)",UUID.randomUUID(),teamB,master);
        status(403,()->as(m,()->service.list(filter(null,false,50,null))));
    }
    @Test void auditFailureRollsBackCustomerHistoryAndReceipt(){
        Session s=signIn(seller);audit.fail.set(true);
        status(503,()->as(s,()->service.create(data("rollback@example.test"),"rollback")));
        assertThat(count("select count(*) from customers")).isZero();assertThat(count("select count(*) from customer_history")).isZero();
        assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='CUSTOMER' and outcome='FAILURE'")).isEqualTo(1);
        create(s,"rollback@example.test","rollback");
        assertThat(count("select count(*) from customers")).isEqualTo(1);
    }
    @Test void concurrentVersionAndIdempotency() throws Exception {
        Session s=signIn(seller);var input=data("parallel@example.test");
        try(var pool=Executors.newFixedThreadPool(2)){
            var go=new CountDownLatch(1);
            Callable<IdentityPorts.Receipt> create=()->{go.await();return as(s,()->service.create(input,"parallel"));};
            var a=pool.submit(create);var b=pool.submit(create);go.countDown();
            var first=a.get(20,TimeUnit.SECONDS);assertThat(b.get(20,TimeUnit.SECONDS)).isEqualTo(first);UUID id=id(first);
            var start=new CountDownLatch(1);
            java.util.function.Function<String,Callable<Integer>> change=k->()->{start.await();try{as(s,()->service.patch(id,new Patch(0,Map.of("name",k)),k));return 200;}catch(IdentityException e){return e.status();}};
            var c=pool.submit(change.apply("one"));var d=pool.submit(change.apply("two"));start.countDown();
            assertThat(List.of(c.get(20,TimeUnit.SECONDS),d.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(count("select count(*) from customers")).isEqualTo(1);
        assertThat(count("select count(*) from customer_history")).isEqualTo(2);
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(2);
    }
    @Test void httpControllerWithRealSessionAndFacadeButNoGlobalActivation() throws Exception {
        Session s=signIn(seller);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new CustomerController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());
        // CSRF produced by the real A104 controller using the current session.
        var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);
        String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("kind","PERSON","name","Synthetic","email","http@example.test"));
        var post=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/customers");
        mvc.perform(post.cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","http").contentType("application/json").content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var good=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/customers").cookie(cookie)
            .header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(body);
        var result=mvc.perform(good).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        UUID id=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/customers/"+id).cookie(cookie))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        var bad=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/v1/customers/"+id).cookie(cookie)
            .header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","bad").contentType("application/json")
            .content("{\"expectedVersion\":0,\"ownerUserId\":\""+peer+"\"}");
        mvc.perform(bad).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        assertThat(count("select count(*) from customers where owner_user_id=? and version=0",seller)).isEqualTo(1);
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);
    }

    @Test void duplicateScopeDoesNotRevealHiddenPortfolioOrInactiveRecord(){
        Session s=signIn(seller),p=signIn(peer);
        UUID original=create(s,"same@example.test","one");
        UUID separate=create(p,"same@example.test","peer");
        assertThat(separate).isNotEqualTo(original);
        status(404,()->as(p,()->service.get(original)));
        j.update("update customers set active=false where id=?",original);
        status(404,()->as(s,()->service.get(original)));
        UUID replacement=create(s,"same@example.test","replacement");
        assertThat(replacement).isNotEqualTo(original);
        status(409,()->as(s,()->service.create(data("same@example.test"),"active-duplicate")));
        assertThat(as(s,()->service.list(filter("same@example.test",false,50,null))).items()).extracting(View::id).containsExactly(replacement);
    }
    @Test void historyCursorCannotBeReusedAcrossCustomers(){
        Session s=signIn(seller);
        UUID a=create(s,"history-a@example.test","a"),b=create(s,"history-b@example.test","b");
        as(s,()->service.patch(a,new Patch(0,Map.of("name","Changed")),"update"));
        var page=as(s,()->service.history(a,1,null));
        assertThat(page.nextCursor()).isNotNull();
        status(400,()->as(s,()->service.history(b,1,page.nextCursor())));
        approved.remove(HISTORY);
        status(403,()->as(s,()->service.history(a,1,page.nextCursor())));
    }
}

package com.atlantic.crm.importcsv;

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
import static com.atlantic.crm.importcsv.ImportModel.*;
import static com.atlantic.crm.importcsv.ImportService.*;

@Testcontainers
class ImportPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("importcsv_a114_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A114-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(PREVIEW,COMMIT,CREATE,QUEUE);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    ImportService service;
    byte[] tokenKey;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    ImportTestDatabase.Audit audit;
    Set<String> approved;
    boolean queueAllowed,formatAllowed,originAllowed;

    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/importcsv_a114_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);ImportTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate importcsv_rows,leads,seller_profiles,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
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
        audit=new ImportTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);queueAllowed=true;formatAllowed=true;originAllowed=true;
        tokenKey=key();
        service=new ImportService(new JdbcImportRepository(j),sessions,policy(),
            new ImportTestDatabase.Receipts(j),audit,tokenKey,JSON,CLOCK,manager);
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
    ImportPolicy policy(){return new ImportPolicy(){
        public boolean approved(String r,String c,Scope s){return approved.contains(c);}
        public boolean queueEligible(UUID a,String r,UUID t){return queueAllowed;}
        public boolean formatAndDedupApproved(String r,Scope s,UUID t){return formatAllowed;}
        public boolean originApproved(String r,String origin){return originAllowed;}
    };}
    static String csv(String name,String phone){return "name,phone\n"+name+","+phone+"\n";}
    static final String PHONE="+5537999991234",OTHER="+12025550101";
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    Preview preview(Session s,String csv){return as(s,()->service.preview(csv));}
    IdentityPorts.Receipt commit(Session s,String csv,Preview p,String key){return as(s,()->service.commit(csv,p.token(),key));}
    int created(IdentityPorts.Receipt r){return JSON.readTree(r.json()).get("created").asInt();}
    @Test void anonymousAndUnapprovedMasterDenied(){
        String c=csv("Synthetic",PHONE);status(401,()->service.preview(c));Session m=signIn(master);approved.clear();
        status(403,()->preview(m,c));assertThat(count("select count(*) from leads")).isZero();
    }
    @Test void previewDoesNotWriteLeadsAndCommitCreatesWaiting(){
        Session s=signIn(seller);String c="name,phone,email,origin,interest\nSynthetic,+55 (37) 99999-1234,TEST@example.test,Manual,Drone\n";
        Preview p=preview(s,c);assertThat(p.ready()).isEqualTo(1);assertThat(p.blocked()).isZero();
        assertThat(count("select count(*) from leads")).isZero();assertThat(count("select count(*) from importcsv_rows")).isZero();
        var r=commit(s,c,p,"first");assertThat(r.status()).isEqualTo(201);assertThat(created(r)).isEqualTo(1);
        assertThat(r.json()).doesNotContain(PHONE,"Synthetic","example.test");
        assertThat(count("select count(*) from leads where team_id=? and assignee_id is null and state='WAITING' and version=0 and phone=? and email='test@example.test' and origin='Manual'",teamA,PHONE)).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where target_type='LEAD' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void invalidRowsBlockEntireBatch(){
        Session s=signIn(seller);String c="name,phone,document\nGood,"+PHONE+",\nBad,"+OTHER+",123\n";
        Preview p=preview(s,c);assertThat(p.ready()).isEqualTo(1);assertThat(p.blocked()).isEqualTo(1);
        assertThat(p.rows().get(1).code()).isEqualTo("UNSUPPORTED_FIELD");status(409,()->commit(s,c,p,"blocked"));
        assertThat(count("select count(*) from leads")).isZero();assertThat(count("select count(*) from idempotency_records")).isZero();
    }
    @Test void exactIntraAndInterFileDuplicatesAreNoOp(){
        Session s=signIn(seller);String c="name,phone\nSame,"+PHONE+"\nSame,+55 (37) 99999-1234\n";
        Preview p=preview(s,c);assertThat(p.ready()).isEqualTo(1);assertThat(p.duplicates()).isEqualTo(1);assertThat(created(commit(s,c,p,"one"))).isEqualTo(1);
        Preview again=preview(s,c);assertThat(again.ready()).isZero();assertThat(again.duplicates()).isEqualTo(2);
        assertThat(created(commit(s,c,again,"two"))).isZero();assertThat(count("select count(*) from leads")).isEqualTo(1);
    }
    @Test void conflictingSamePhoneNeverOverwrites(){
        Session s=signIn(seller);String c=csv("Original",PHONE);commit(s,c,preview(s,c),"one");
        String different=csv("Changed",PHONE);Preview p=preview(s,different);assertThat(p.rows().getFirst().status()).isEqualTo(Status.CONFLICT);
        status(409,()->commit(s,different,p,"two"));assertThat(j.queryForObject("select name from leads",String.class)).isEqualTo("Original");
        String intra="name,phone\nA,"+OTHER+"\nB,"+OTHER+"\n";assertThat(preview(s,intra).blocked()).isEqualTo(1);
    }
    @Test void duplicateScopeNeverConsultsOtherActorsOrManualLeads(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider);String c=csv("Same",PHONE);
        j.update("insert into leads(id,name,phone,state,team_id,version,created_at,updated_at) values(?,'Manual',?,'WAITING',?,0,now(),now())",UUID.randomUUID(),PHONE,teamA);
        commit(s,c,preview(s,c),"s");assertThat(preview(p,c).ready()).isEqualTo(1);assertThat(preview(o,c).ready()).isEqualTo(1);
        commit(p,c,preview(p,c),"p");commit(o,c,preview(o,c),"o");
        assertThat(count("select count(*) from importcsv_rows")).isEqualTo(3);assertThat(count("select count(*) from leads")).isEqualTo(4);
    }
    @Test void previewBoundToActorFileAndCurrentPlan(){
        Session s=signIn(seller),p=signIn(peer);String c=csv("Same",PHONE);Preview first=preview(s,c);
        status(409,()->commit(p,c,first,"other"));status(409,()->commit(s,csv("Changed",PHONE),first,"changed"));
        commit(s,c,first,"one");status(409,()->commit(s,c,first,"stale"));
        assertThat(count("select count(*) from leads")).isEqualTo(1);
    }
    @Test void replaySameKeyReauthorizesAndConflictHash(){
        Session s=signIn(seller);String c=csv("Same",PHONE);Preview p=preview(s,c);
        var r=commit(s,c,p,"same");assertThat(commit(s,c,p,"same")).isEqualTo(r);
        String other=csv("Other",OTHER);Preview po=preview(s,other);status(409,()->commit(s,other,po,"same"));
        approved.remove(COMMIT);status(403,()->commit(s,c,p,"same"));
        assertThat(count("select count(*) from leads")).isEqualTo(1);
    }
    @Test void queueAndOriginPolicyAreRequired(){
        Session s=signIn(seller);String c=csv("Same",PHONE);queueAllowed=false;status(403,()->preview(s,c));queueAllowed=true;
        formatAllowed=false;status(403,()->preview(s,c));formatAllowed=true;originAllowed=false;
        Preview p=preview(s,c);assertThat(p.rows().getFirst().status()).isEqualTo(Status.POLICY_DENIED);
        status(403,()->commit(s,c,p,"no"));originAllowed=true;Preview ok=preview(s,c);originAllowed=false;status(403,()->commit(s,c,ok,"no"));
    }
    @Test void persistedGrantAndSessionRevocationDenyReplay(){
        Session s=signIn(seller);String c=csv("Same",PHONE);Preview p=preview(s,c);commit(s,c,p,"one");
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",COMMIT);
        status(403,()->commit(s,c,p,"one"));auth.logout(s.token());status(401,()->preview(s,c));
    }
    @Test void auditFailureRollsBackAllEffects(){
        Session s=signIn(seller);String c=csv("Same",PHONE);Preview p=preview(s,c);audit.fail.set(true);
        status(503,()->commit(s,c,p,"fail"));assertThat(count("select count(*) from leads")).isZero();
        assertThat(count("select count(*) from importcsv_rows")).isZero();assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='IMPORTCSV' and outcome='FAILURE'")).isEqualTo(1);
        assertThat(created(commit(s,c,p,"fail"))).isEqualTo(1);
    }
    @Test void concurrentSameKeyReturnsOneReceipt() throws Exception{
        Session s=signIn(seller);String c=csv("Same",PHONE);Preview p=preview(s,c);
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);Callable<IdentityPorts.Receipt> f=()->{go.await();return commit(s,c,p,"same");};
            var a=pool.submit(f);var b=pool.submit(f);go.countDown();assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(b.get(20,TimeUnit.SECONDS));}
        assertThat(count("select count(*) from leads")).isEqualTo(1);
    }
    @Test void concurrentDifferentKeysRequireNewPreview() throws Exception{
        Session s=signIn(seller);String c=csv("Same",PHONE);Preview p=preview(s,c);
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);java.util.function.Function<String,Callable<Integer>> f=k->()->{go.await();try{return commit(s,c,p,k).status();}catch(IdentityException e){return e.status();}};
            var a=pool.submit(f.apply("a"));var b=pool.submit(f.apply("b"));go.countDown();assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);}
        assertThat(count("select count(*) from leads")).isEqualTo(1);
    }
    @Test void expiredPreviewCannotCreateButSameKeyReceiptSurvives(){
        Session s=signIn(seller);String c=csv("Same",PHONE),other=csv("Other",OTHER);
        Preview p=preview(s,c),p2=preview(s,other);var r=commit(s,c,p,"one");
        service=new ImportService(new JdbcImportRepository(j),sessions,policy(),new ImportTestDatabase.Receipts(j),audit,tokenKey,JSON,Clock.offset(CLOCK,Duration.ofMinutes(10)),manager);
        assertThat(commit(s,c,p,"one")).isEqualTo(r);status(409,()->commit(s,other,p2,"expired"));
        assertThat(count("select count(*) from leads")).isEqualTo(1);
    }
    @Test void httpRealSessionAndCsrf() throws Exception{
        Session s=signIn(seller);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new ImportController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);String csrf=authController.csrf(request).getBody().csrfToken();
        String c=csv("Synthetic",PHONE),body=JSON.writeValueAsString(Map.of("csv",c));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/lead-imports/preview").cookie(cookie).header("Origin",ORIGIN).contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/lead-imports/preview").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        String token=JSON.readTree(result.getResponse().getContentAsString()).get("token").asText();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/lead-imports").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(JSON.writeValueAsString(Map.of("csv",c,"token",token)))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
    }
}

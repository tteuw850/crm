package com.atlantic.crm.security;

import com.atlantic.crm.CrmApplication;
import com.atlantic.crm.auth.Argon2idPasswords;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.shared.JdbcIdempotency;
import java.net.URI;
import java.net.http.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
@SpringBootTest(classes={CrmApplication.class,A108HttpPostgresTest.TestBeans.class},
    webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "crm.api.enabled=true","crm.auth.enabled=true","crm.identity.enabled=true",
        "crm.api.browser-origin=http://localhost:3000","crm.api.dev-loopback=true",
        "spring.flyway.enabled=false","spring.sql.init.mode=never"})
class A108HttpPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("security_a108_test");
    static final String ORIGIN="http://localhost:3000",PASSWORD="A108-Synthetic-Password-Only";
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    static final List<String> ADMIN=List.of("identity.user.read","identity.user.manage","identity.role.read","identity.role.assign",
        "identity.team.read","identity.team.manage","identity.seller.read","identity.seller.manage","session.other.revoke");
    static final List<String> OWN=List.of("session.self.read","session.self.revoke");
    @DynamicPropertySource static void keys(DynamicPropertyRegistry r) {
        for(String key:List.of("csrf","rate","cursor")) {
            byte[] b=new byte[32]; new java.security.SecureRandom().nextBytes(b);
            String value=Base64.getEncoder().encodeToString(b); r.add("crm.api."+key+"-key",()->value);
        }
    }
    static final class MutableClock extends Clock {
        private volatile Instant instant=Instant.parse("2026-11-26T13:00:00Z");
        @Override public Instant instant() { return instant; }
        void advance(Duration d) { instant=instant.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { if(!ZoneOffset.UTC.equals(zone)) throw new IllegalArgumentException(); return this; }
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class TestBeans {
        @Bean DataSource dataSource() {
            if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/security_a108_test"))
                throw new IllegalStateException("Disposable database required");
            var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
            A108TestSchema.create(ds); return ds;
        }
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired Argon2idPasswords passwords;
    @Autowired com.atlantic.crm.auth.AuthIdentitySessions sessions;
    @Autowired com.atlantic.crm.security.filter.ApiDenials denials;
    @Autowired JdbcIdempotency idempotency;
    @Autowired IdentityPorts.Audit audit;
    @Autowired JpaTransactionManager manager;
    @Autowired MutableClock clock;
    @LocalServerPort int port;
    UUID master,seller,other;
    String passwordHash;

    @BeforeEach void reset() {
        clock.advance(Duration.ofHours(1)); // clears prior fixed-window rate-limit state
        jdbc.execute("truncate audit_events,idempotency_records,sessions,team_members,seller_profiles,user_roles,role_permissions,permissions,teams,roles,users");
        for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL")) {
            jdbc.update("insert into roles values (?,?,?,true,0,?,?)",UUID.randomUUID(),role,role,ts(),ts());
        }
        for(String code:ADMIN) grant(code,List.of("MASTER"));
        for(String code:OWN) grant(code,List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"));
        passwordHash=passwords.encode(PASSWORD);
        master=user("master@example.test","MASTER","ACTIVE");
        seller=user("seller@example.test","SELLER_INTERNAL","ACTIVE");
        other=user("other@example.test","MASTER","ACTIVE");
    }
    private Timestamp ts() { return Timestamp.from(clock.instant()); }
    private void grant(String code,List<String> roles) {
        UUID p=UUID.randomUUID(); jdbc.update("insert into permissions values (?,?,?)",p,code,code);
        for(String role:roles) jdbc.update("insert into role_permissions values (?,?,(select id from permissions where id=?),?,null)",
            UUID.randomUUID(),jdbc.queryForObject("select id from roles where code=?",UUID.class,role),p,ts());
    }
    private UUID user(String email,String role,String status) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into users values (?,?,?,?,?,?,0,0,?,?,null)",id,"Synthetic",email,email,
            "ACTIVE".equals(status)?passwordHash:null,status,ts(),ts());
        jdbc.update("insert into user_roles values (?,?,(select id from roles where code=?),?,null,null,null)",UUID.randomUUID(),id,role,ts());
        return id;
    }
    private HttpResponse<String> req(String method,String path,String cookie,String csrf,String origin,String body,String key) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(20));
        if(cookie!=null)b.header("Cookie",cookie);
        if(csrf!=null)b.header("X-CSRF-Token",csrf);
        if(origin!=null)b.header("Origin",origin);
        if(key!=null)b.header("Idempotency-Key",key);
        if(body!=null)b.header("Content-Type","application/json");
        return HTTP.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    private static String cookie(HttpResponse<String> r,String name) {
        return r.headers().allValues("Set-Cookie").stream().filter(c->c.startsWith(name+"=")).findFirst().orElseThrow().split(";",2)[0];
    }
    private record Pre(String cookie,String csrf) {}
    private Pre pre() throws Exception {
        var r=req("GET","/api/v1/auth/csrf",null,null,null,null,null);
        assertThat(r.statusCode()).isEqualTo(200);
        return new Pre(cookie(r,"crm_dev_pre"),JSON.readTree(r.body()).get("csrfToken").asText());
    }
    private HttpResponse<String> loginResponse(String email,String password,Pre p) throws Exception {
        return req("POST","/api/v1/auth/login",p.cookie(),p.csrf(),ORIGIN,
            JSON.writeValueAsString(Map.of("email",email,"password",password)),null);
    }
    private String login(String email) throws Exception {
        var r=loginResponse(email,PASSWORD,pre()); assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).doesNotContain("passwordHash","tokenHash","authzVersion");
        return cookie(r,"crm_dev_session");
    }
    private String csrf(String session) throws Exception {
        var r=req("GET","/api/v1/auth/csrf",session,null,null,null,null);
        assertThat(r.statusCode()).isEqualTo(200);
        return JSON.readTree(r.body()).get("csrfToken").asText();
    }
    private static void problem(HttpResponse<String> r,int code) {
        assertThat(r.statusCode()).isEqualTo(code);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
        assertThat(JSON.readTree(r.body()).get("status").asInt()).isEqualTo(code);
        assertThat(r.body()).doesNotContain(PASSWORD,"password_hash","stackTrace");
    }
    private int count(String sql,Object... args) { return Objects.requireNonNull(jdbc.queryForObject(sql,Integer.class,args)); }

    @Test void realHttpLoginMeIdentityAndFallback() throws Exception {
        problem(req("GET","/api/v1/users",null,null,null,null,null),401);
        String session=login("master@example.test");
        var me=req("GET","/api/v1/auth/me",session,null,null,null,null);
        assertThat(me.statusCode()).isEqualTo(200); assertThat(JSON.readTree(me.body()).get("id").asText()).isEqualTo(master.toString());
        assertThat(req("GET","/api/v1/users",session,null,null,null,null).statusCode()).isEqualTo(200);
        assertThat(req("GET","/api/v1/users/"+seller,session,null,null,null,null).statusCode()).isEqualTo(200);
        assertThat(req("GET","/actuator/health",null,null,null,null,null).statusCode()).isEqualTo(200);
        assertThat(req("GET","/private",session,null,null,null,null).statusCode()).isEqualTo(401);
        problem(req("GET","/api/v1/unreviewed",session,null,null,null,null),403);
        assertThat(count("select count(*) from sessions where user_id=? and octet_length(token_hash)=32",master)).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where action='AUTH_LOGIN' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void bolaAndCapabilityRevocation() throws Exception {
        String s=login("seller@example.test");
        problem(req("GET","/api/v1/users",s,null,null,null,null),403);
        problem(req("GET","/api/v1/users/"+master,s,null,null,null,null),404);
        problem(req("GET","/api/v1/users/"+UUID.randomUUID(),s,null,null,null,null),404);
        String m=login("master@example.test");
        UUID mSession=jdbc.queryForObject("select id from sessions where user_id=?",UUID.class,master);
        problem(req("DELETE","/api/v1/auth/sessions/"+mSession,s,csrf(s),ORIGIN,null,null),404);
        jdbc.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='MASTER') and permission_id=(select id from permissions where code='identity.user.read')",ts());
        problem(req("GET","/api/v1/users",m,null,null,null,null),403);
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void csrfOriginAndBodyLimit() throws Exception {
        var p=pre();
        String body=JSON.writeValueAsString(Map.of("email","master@example.test","password",PASSWORD));
        problem(req("POST","/api/v1/auth/login",p.cookie(),"invalid",ORIGIN,body,null),403);
        problem(req("POST","/api/v1/auth/login",p.cookie(),p.csrf(),null,body,null),403);
        problem(req("POST","/api/v1/auth/login",p.cookie(),p.csrf(),"https://other.example.test",body,null),403);
        problem(req("POST","/api/v1/auth/login",p.cookie(),p.csrf(),ORIGIN,"x".repeat(65537),null),413);
        String s=login("master@example.test");
        problem(req("POST","/api/v1/auth/renew",s,"invalid",ORIGIN,null,null),403);
        problem(req("GET","/api/v1/auth/me",s,null,"https://other.example.test",null,null),403);
        assertThat(count("select count(*) from sessions")).isEqualTo(1);
    }
    @Test void corsExactOriginOnly() throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/users"))
            .header("Origin",ORIGIN).header("Access-Control-Request-Method","POST")
            .header("Access-Control-Request-Headers","Content-Type,X-CSRF-Token,Idempotency-Key")
            .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build();
        var allowed=HTTP.send(b,HttpResponse.BodyHandlers.ofString());
        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(ORIGIN);
        var bad=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/users"))
            .header("Origin","https://other.example.test").header("Access-Control-Request-Method","POST")
            .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build();
        var denied=HTTP.send(bad,HttpResponse.BodyHandlers.ofString()); problem(denied,403);
        assertThat(denied.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }
    @Test void realRateLimitAndInvalidUsers() throws Exception {
        user("pending@example.test","SELLER_INTERNAL","PENDING_ACTIVATION");
        user("disabled@example.test","SELLER_INTERNAL","DISABLED");
        Pre p=pre();
        problem(loginResponse("pending@example.test",PASSWORD,p),401);
        problem(loginResponse("disabled@example.test",PASSWORD,p),401);
        problem(loginResponse("unknown@example.test",PASSWORD,p),401);
        for(int i=0;i<5;i++) problem(loginResponse("master@example.test","wrong",p),401);
        var limited=loginResponse("master@example.test",PASSWORD,p); problem(limited,429);
        assertThat(limited.headers().firstValue("Retry-After")).isPresent();
        assertThat(count("select count(*) from sessions")).isZero();
    }
    @Test void revokedAndExpiredSessionsCannotAuthenticate() throws Exception {
        String s=login("seller@example.test");
        String bound=csrf(s);
        assertThat(req("POST","/api/v1/auth/logout",s,bound,ORIGIN,null,null).statusCode()).isEqualTo(204);
        problem(req("GET","/api/v1/auth/me",s,null,null,null,null),401);
        String m=login("master@example.test");
        clock.advance(Duration.ofMinutes(30)); problem(req("GET","/api/v1/users",m,null,null,null,null),401);
        String o=login("other@example.test");
        jdbc.update("update users set status='DISABLED',authz_version=authz_version+1 where id=?",other);
        problem(req("GET","/api/v1/auth/me",o,null,null,null,null),401);
    }
    @Test void concurrentRenewOnlyOneWins() throws Exception {
        String s=login("master@example.test"),c=csrf(s);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            Callable<HttpResponse<String>> work=()->{ start.await(); return req("POST","/api/v1/auth/renew",s,c,ORIGIN,null,null); };
            var a=pool.submit(work);var b=pool.submit(work);start.countDown();
            var ra=a.get(25,TimeUnit.SECONDS);var rb=b.get(25,TimeUnit.SECONDS);
            assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(204,401);
            String next=cookie(ra.statusCode()==204?ra:rb,"crm_dev_session");
            problem(req("GET","/api/v1/auth/me",s,null,null,null,null),401);
            assertThat(req("GET","/api/v1/auth/me",next,null,null,null,null).statusCode()).isEqualTo(200);
            assertThat(count("select count(*) from sessions where token_version=1")).isEqualTo(1);
        }
    }
    @Test void unavailableMutationVerifierAndAuditFailClosed() throws Exception {
        String s=login("master@example.test");
        // Isolated filter failure injection, using a real persisted session. Normal HTTP uses the real facade.
        var filter=new com.atlantic.crm.security.filter.ApiSessionFilter(sessions,request->{throw new IllegalStateException("Synthetic unavailable dependency");},denials);
        var request=new MockHttpServletRequest("POST","/api/v1/users");
        request.setCookies(new Cookie("crm_dev_session",s.split("=",2)[1]));
        request.addHeader("Origin",ORIGIN); request.addHeader("X-CSRF-Token",csrf(s));
        var response=new org.springframework.mock.web.MockHttpServletResponse();
        filter.doFilter(request,response,(req,res)->{throw new AssertionError("Unavailable verifier must not reach controller");});
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(JSON.readTree(response.getContentAsString()).get("status").asInt()).isEqualTo(503);
        assertThat(count("select count(*) from users")).isEqualTo(3);
        assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(count("select count(*) from audit_events where action='API_SECURITY_UNAVAILABLE' and outcome='FAILURE' and actor_user_id=?",master)).isEqualTo(1);
        jdbc.execute("alter table audit_events rename to audit_unavailable_test");
        try { problem(req("GET","/api/v1/users",null,null,null,null,null),503); }
        finally { jdbc.execute("alter table audit_unavailable_test rename to audit_events"); }
    }
    @Test void realIdentityServicePersistentReceiptAndAdminRevocation() throws Exception {
        String m=login("master@example.test"),s=login("seller@example.test");
        String c=csrf(m), body=createBody("created@example.test");
        var first=req("POST","/api/v1/users",m,c,ORIGIN,body,"create");
        assertThat(first.statusCode()).isEqualTo(201);
        var replay=req("POST","/api/v1/users",m,c,ORIGIN,body,"create");
        assertThat(replay.statusCode()).isEqualTo(201); assertThat(replay.body()).isEqualTo(first.body());
        UUID id=UUID.fromString(JSON.readTree(first.body()).get("id").asText());
        String patch="{\"expectedVersion\":0,\"name\":\"Renamed\"}";
        var changed=req("PATCH","/api/v1/users/"+id,m,c,ORIGIN,patch,"patch");
        assertThat(changed.statusCode()).isEqualTo(200);
        assertThat(req("PATCH","/api/v1/users/"+id,m,c,ORIGIN,patch,"patch").body()).isEqualTo(changed.body());
        problem(req("PATCH","/api/v1/users/"+id,m,c,ORIGIN,patch,"new-key"),409);
        problem(req("POST","/api/v1/users",m,c,ORIGIN,createBody("conflicting@example.test"),"create"),409);
        assertThat(req("POST","/api/v1/users/"+seller+"/sessions/revoke",m,c,ORIGIN,"{\"reason\":\"Synthetic reason\"}","revoke").statusCode()).isEqualTo(204);
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(3);
        assertThat(count("select count(*) from users where email_normalized='created@example.test' and version=1")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and reason_code='VERSION_CONFLICT'")).isEqualTo(1);
        problem(req("GET","/api/v1/auth/me",s,null,null,null,null),401);
    }
    @Test void receiptConcurrentReservationAndRollbackAudit() throws Exception {
        var tx=new TransactionTemplate(manager); var key=new IdentityPorts.Key(master,"POST","/api/v1/users","parallel");
        String hash="a".repeat(64); var inserted=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(st->idempotency.execute(key,hash,clock.instant(),()->{
                inserted.countDown();try { if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("barrier"); }
                catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
                return new IdentityPorts.Receipt(201,"{}");
            })));
            assertThat(inserted.await(10,TimeUnit.SECONDS)).isTrue();
            try {
                var e=assertThrows(IdentityException.class,()->tx.execute(st->idempotency.execute(key,hash,clock.instant(),()->{throw new AssertionError("duplicated");})));
                assertThat(e.code()).isEqualTo("IDEMPOTENCY_PENDING");
            } finally { release.countDown(); }
            assertThat(first.get(15,TimeUnit.SECONDS).status()).isEqualTo(201);
        }
        assertThat(tx.execute(st->idempotency.execute(key,hash,clock.instant(),()->{throw new AssertionError("duplicated");})).status()).isEqualTo(201);
        var rollbackKey=new IdentityPorts.Key(master,"POST","/api/v1/users","rollback");
        assertThrows(IllegalStateException.class,()->tx.execute(st->idempotency.execute(rollbackKey,hash,clock.instant(),()->{
            audit.success(new IdentityPorts.Event(master,"TEST_MUTATION","USER",master,"SUCCESS",null,UUID.randomUUID(),clock.instant(),Map.of()));
            throw new IllegalStateException("synthetic rollback");
        })));
        assertThat(count("select count(*) from idempotency_records where idem_key='rollback'")).isZero();
        assertThat(count("select count(*) from audit_events where action='TEST_MUTATION'")).isZero();
    }

    @Test void invalidCorsPreflightMethodAndHeaderReturnProblemDetails() throws Exception {
        for(String[] pair:List.of(new String[]{"TRACE","Content-Type"},new String[]{"POST","X-User-Id"})) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/users"))
                .header("Origin",ORIGIN).header("Access-Control-Request-Method",pair[0])
                .header("Access-Control-Request-Headers",pair[1]).method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build();
            var denied=HTTP.send(request,HttpResponse.BodyHandlers.ofString());
            problem(denied,403);
            assertThat(denied.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        }
    }
    @Test void persistentReplayReauthorizesBeforeReturningReceipt() throws Exception {
        String m=login("master@example.test");
        String c=csrf(m),body=createBody("replay@example.test");
        assertThat(req("POST","/api/v1/users",m,c,ORIGIN,body,"current-scope").statusCode()).isEqualTo(201);
        jdbc.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='MASTER') and permission_id=(select id from permissions where code='identity.user.manage')",ts());
        problem(req("POST","/api/v1/users",m,c,ORIGIN,body,"current-scope"),403);
        assertThat(count("select count(*) from users where email_normalized='replay@example.test'")).isEqualTo(1);
        assertThat(count("select count(*) from idempotency_records where idem_key='current-scope'")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and reason_code='FORBIDDEN'")).isEqualTo(1);
    }
    @Test void chunkedRequestBodyLimitIsEnforced() throws Exception {
        Pre p=pre();
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/auth/login"))
            .header("Origin",ORIGIN).header("Cookie",p.cookie()).header("X-CSRF-Token",p.csrf())
            .header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofInputStream(()->new java.io.ByteArrayInputStream(new byte[65537]))).build();
        problem(HTTP.send(request,HttpResponse.BodyHandlers.ofString()),413);
        assertThat(count("select count(*) from sessions")).isZero();
    }

    private static String createBody(String email) {
        return JSON.writeValueAsString(Map.of("name","Synthetic","email",email,"teamIds",List.of()));
    }
    @Test void businessCsrfFailuresNeverPersistEffectOrReceipt() throws Exception {
        String m=login("master@example.test"),o=login("other@example.test");
        String c=csrf(m),foreign=csrf(o),body=createBody("csrf-denied@example.test");
        problem(req("POST","/api/v1/users",m,null,ORIGIN,body,"missing"),403);
        problem(req("POST","/api/v1/users",m,"invalid",ORIGIN,body,"invalid"),403);
        problem(req("POST","/api/v1/users",m,foreign,ORIGIN,body,"foreign"),403);
        problem(req("POST","/api/v1/users",m,c,"https://other.example.test",body,"origin"),403);
        problem(req("POST","/api/v1/users",m,c,null,body,"no-origin"),403);
        problem(req("POST","/api/v1/users",null,c,ORIGIN,body,"anonymous"),401);
        clock.advance(Duration.ofMinutes(10));
        problem(req("POST","/api/v1/users",m,c,ORIGIN,body,"expired"),403);
        assertThat(count("select count(*) from users")).isEqualTo(3);
        assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and target_type='API'")).isEqualTo(7);
        assertThat(count("select count(*) from audit_events where outcome='SUCCESS' and target_type='USER'")).isZero();
        assertThat(req("POST","/api/v1/users",m,csrf(m),ORIGIN,body,"fresh").statusCode()).isEqualTo(201);
        assertThat(count("select count(*) from users where email_normalized='csrf-denied@example.test'")).isEqualTo(1);
    }
    @Test void rotationInvalidatesOldCsrfForBusinessMutations() throws Exception {
        String m=login("master@example.test"),c=csrf(m),body=createBody("rotated@example.test");
        var renewed=req("POST","/api/v1/auth/renew",m,c,ORIGIN,null,null);
        assertThat(renewed.statusCode()).isEqualTo(204);
        String next=cookie(renewed,"crm_dev_session");
        problem(req("POST","/api/v1/users",m,c,ORIGIN,body,"old-session"),401);
        problem(req("POST","/api/v1/users",next,c,ORIGIN,body,"old-csrf"),403);
        assertThat(count("select count(*) from users")).isEqualTo(3);
        assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(req("POST","/api/v1/users",next,csrf(next),ORIGIN,body,"fresh").statusCode()).isEqualTo(201);
    }
    @Test void validCsrfDoesNotBypassResourceOrCapabilityAuthorization() throws Exception {
        String s=login("seller@example.test"),c=csrf(s);
        String patch="{\"expectedVersion\":0,\"name\":\"Forbidden\"}";
        problem(req("PATCH","/api/v1/users/"+master,s,c,ORIGIN,patch,"foreign"),404);
        problem(req("PATCH","/api/v1/users/"+UUID.randomUUID(),s,c,ORIGIN,patch,"missing"),404);
        problem(req("POST","/api/v1/users",s,c,ORIGIN,createBody("forbidden@example.test"),"create"),403);
        assertThat(count("select count(*) from users where version<>0 or name='Forbidden'")).isZero();
        assertThat(count("select count(*) from users")).isEqualTo(3);
        assertThat(count("select count(*) from idempotency_records")).isZero();
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void concurrentHttpReplayPersistsExactlyOnce() throws Exception {
        String m=login("master@example.test"),c=csrf(m),body=createBody("concurrent@example.test");
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            Callable<HttpResponse<String>> work=()->{start.await();return req("POST","/api/v1/users",m,c,ORIGIN,body,"parallel-http");};
            var a=pool.submit(work); var b=pool.submit(work);start.countDown();
            var ra=a.get(25,TimeUnit.SECONDS);var rb=b.get(25,TimeUnit.SECONDS);
            assertThat(ra.statusCode()).isEqualTo(201); assertThat(rb.statusCode()).isEqualTo(201);
            assertThat(ra.body()).isEqualTo(rb.body());
        }
        assertThat(count("select count(*) from users where email_normalized='concurrent@example.test'")).isEqualTo(1);
        assertThat(count("select count(*) from idempotency_records where idem_key='parallel-http'")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where action='POST /api/v1/users' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void persistentAuditFailureRollsBackHttpMutationAndReceipt() throws Exception {
        String m=login("master@example.test"),c=csrf(m),body=createBody("rollback-http@example.test");
        jdbc.execute("alter table audit_events add constraint reject_success_test check(outcome<>'SUCCESS') not valid");
        try {
            problem(req("POST","/api/v1/users",m,c,ORIGIN,body,"rollback-http"),503);
            assertThat(count("select count(*) from users where email_normalized='rollback-http@example.test'")).isZero();
            assertThat(count("select count(*) from idempotency_records where idem_key='rollback-http'")).isZero();
            assertThat(count("select count(*) from audit_events where action='POST /api/v1/users' and outcome='FAILURE'")).isEqualTo(1);
        } finally { jdbc.execute("alter table audit_events drop constraint reject_success_test"); }
        assertThat(req("POST","/api/v1/users",m,c,ORIGIN,body,"rollback-http").statusCode()).isEqualTo(201);
        assertThat(count("select count(*) from users where email_normalized='rollback-http@example.test'")).isEqualTo(1);
    }
}

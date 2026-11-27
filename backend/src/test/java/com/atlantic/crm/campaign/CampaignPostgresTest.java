package com.atlantic.crm.campaign;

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
import static com.atlantic.crm.campaign.CampaignModel.*;
import static com.atlantic.crm.campaign.CampaignService.*;

@Testcontainers
class CampaignPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("campaign_a123_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A123-Password",ORIGIN="https://crm.example.test";
    static final Set<String> CAPABILITIES=Set.of(READ,CREATE,UPDATE,ASSIGN,LINK,LEADS,CONVERSION,LEAD,OPPORTUNITY);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    static Argon2idPasswords passwords;
    static String hash;
    CampaignService service;
    AuthSessionService auth;
    AuthLoginService login;
    AuthIdentitySessions sessions;
    AuthHttpSecurity http;
    CampaignTestDatabase.Audit audit;
    Set<String> approved;
    boolean creationAllowed,updateAllowed,destinationAllowed,linkAllowed,conversionAllowed;
    Set<String> referencesAllowed;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,external;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] key(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/campaign_a123_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);CampaignTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate campaign_leads,campaigns,opportunity_stage_history,opportunities,leads,seller_profiles,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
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
        audit=new CampaignTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,key()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,key(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        // Explicit synthetic policy grants. Production has no approved adapter.
        approved=ConcurrentHashMap.newKeySet();approved.addAll(CAPABILITIES);creationAllowed=true;updateAllowed=true;destinationAllowed=true;linkAllowed=true;conversionAllowed=true;referencesAllowed=new HashSet<>();
        service=new CampaignService(new JdbcCampaignRepository(j),sessions,policy(),
            new CampaignTestDatabase.Receipts(j),audit,new IdentityCursor(key()),JSON,CLOCK,manager);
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
    CampaignPolicy policy(){return new CampaignPolicy(){
        public boolean approved(String r,String c,Scope s){return approved.contains(c);}
        public boolean assigneeEligible(UUID a,UUID d,UUID t){return destinationAllowed;}
        public boolean referenceReadApproved(String r,String c,Scope s){return referencesAllowed.contains(c);}
        public boolean creationApproved(String r,Data d){return creationAllowed&&"TEST_CHANNEL".equals(d.channel())&&"TEST_ACTIVE".equals(d.status());}
        public boolean updateApproved(String r,Data p,Data n){return updateAllowed&&"TEST_CHANNEL".equals(n.channel())&&Set.of("TEST_ACTIVE","TEST_INACTIVE").contains(n.status());}
        public boolean filterApproved(String r,String ch,String st){return (ch==null||"TEST_CHANNEL".equals(ch))&&(st==null||Set.of("TEST_ACTIVE","TEST_INACTIVE").contains(st));}
        public boolean attributionApproved(String r,View v,UUID l,String o){return linkAllowed&&"Synthetic origin".equals(o);}
        public boolean conversionDefinitionApproved(String r,View v){return conversionAllowed;}
    };}
    static Data data(String name){return new Data(name,"TEST_CHANNEL","TEST_ACTIVE",LocalDate.parse("2026-11-01"),LocalDate.parse("2026-11-30"));}
    static UUID id(IdentityPorts.Receipt r){return UUID.fromString(JSON.readTree(r.json()).get("id").asText());}
    UUID create(Session s,String name,String key){return as(s,()->id(service.create(new Create(data(name),null),key)));}
    static Filter filter(String q,int limit,String cursor){return new Filter(q,null,null,null,limit,cursor);}
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int status,Runnable f){assertThat(assertThrows(IdentityException.class,f::run).status()).isEqualTo(status);}
    UUID lead(UUID owner,UUID team){
        UUID id=UUID.randomUUID();j.update("insert into leads(id,name,phone,origin,state,assignee_id,team_id,version,created_at,updated_at) values(?,'Synthetic','+5537999991234','Original','WAITING',?,?,0,now(),now())",id,owner,team);return id;
    }
    void opportunity(UUID lead,UUID owner,UUID team,String outcome){
        j.update("insert into opportunities(id,title,stage,outcome,assignee_id,team_id,lead_id,version,created_at,updated_at,closed_at) values(?,'Synthetic','TEST',?,?,?,?,0,now(),now(),?)",
            UUID.randomUUID(),outcome,owner,team,lead,"WON".equals(outcome)?java.sql.Timestamp.from(CLOCK.instant()):null);
    }
    void references(){referencesAllowed.addAll(Set.of(LEAD,OPPORTUNITY));}
    @Test void defaultDenyAndAnonymous(){
        status(401,()->service.list(filter(null,50,null)));Session m=signIn(master);approved.clear();
        status(403,()->as(m,()->service.create(new Create(data("Denied"),seller),"deny")));status(403,()->as(m,()->service.list(filter(null,50,null))));
        assertThat(count("select count(*) from campaigns")).isZero();assertThat(count("select count(*) from audit_events where target_type='CAMPAIGN' and outcome='DENIED'")).isEqualTo(3);
    }
    @Test void createAndReplay(){
        Session s=signIn(seller);creationAllowed=false;status(403,()->as(s,()->service.create(new Create(data("Denied"),null),"deny")));creationAllowed=true;
        var c=new Create(data("First"),null);var r=as(s,()->service.create(c,"create"));assertThat(as(s,()->service.create(c,"create"))).isEqualTo(r);
        status(409,()->as(s,()->service.create(new Create(data("Other"),null),"create")));var v=as(s,()->service.get(id(r)));
        assertThat(v.data()).isEqualTo(data("First"));assertThat(v.teamId()).isEqualTo(teamA);assertThat(v.assigneeId()).isEqualTo(seller);assertThat(v.version()).isZero();
        assertThat(count("select count(*) from campaigns")).isEqualTo(1);assertThat(count("select count(*) from audit_events where target_type='CAMPAIGN' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void assignedCreationRequiresApprovalAndSameTeam(){
        Session sup=signIn(supervisor),s=signIn(seller);approved.remove(ASSIGN);
        status(403,()->as(sup,()->service.create(new Create(data("Assigned"),seller),"no")));approved.add(ASSIGN);
        status(404,()->as(sup,()->service.create(new Create(data("Other"),outsider),"other")));
        destinationAllowed=false;status(404,()->as(sup,()->service.create(new Create(data("Denied"),seller),"deny")));destinationAllowed=true;
        var id=as(sup,()->id(service.create(new Create(data("Assigned"),seller),"yes")));assertThat(as(s,()->service.get(id)).assigneeId()).isEqualTo(seller);
    }
    @Test void searchFiltersPeriodAndCursorScope(){
        Session s=signIn(seller),p=signIn(peer),sup=signIn(supervisor);create(s,"Alpha A","a");create(s,"Alpha B","b");create(p,"Alpha Peer","p");
        var f=new Filter("ALPHA","TEST_CHANNEL","TEST_ACTIVE",LocalDate.parse("2026-11-30"),1,null);
        var first=as(s,()->service.list(f));assertThat(first.items()).hasSize(1);assertThat(first.nextCursor()).isNotNull();
        assertThat(as(s,()->service.list(new Filter("ALPHA","TEST_CHANNEL","TEST_ACTIVE",LocalDate.parse("2026-11-30"),1,first.nextCursor()))).items()).hasSize(1);
        status(400,()->as(p,()->service.list(new Filter("ALPHA","TEST_CHANNEL","TEST_ACTIVE",LocalDate.parse("2026-11-30"),1,first.nextCursor()))));
        assertThat(as(sup,()->service.list(filter("alpha",50,null))).items()).hasSize(3);
        assertThat(as(s,()->service.list(new Filter(null,null,null,LocalDate.parse("2026-12-01"),50,null))).items()).isEmpty();
        status(403,()->as(s,()->service.list(new Filter(null,"UNAPPROVED",null,null,50,null))));
    }
    @Test void updateExplicitStatusAndVersion(){
        Session s=signIn(seller);UUID id=create(s,"Original","create");
        var next=new Data("Edited","TEST_CHANNEL","TEST_INACTIVE",LocalDate.parse("2026-11-01"),LocalDate.parse("2026-12-01"));var p=new Patch(0,next);
        updateAllowed=false;status(403,()->as(s,()->service.patch(id,p,"update")));updateAllowed=true;
        var r=as(s,()->service.patch(id,p,"update"));assertThat(as(s,()->service.patch(id,p,"update"))).isEqualTo(r);
        status(409,()->as(s,()->service.patch(id,p,"stale")));assertThat(as(s,()->service.get(id)).data()).isEqualTo(next);
    }
    @Test void attributionRequiresVisibleAssignedLeadAndSeparatePolicy(){
        Session s=signIn(seller);UUID c=create(s,"Campaign","create"),own=lead(seller,teamA),other=lead(peer,teamA),outside=lead(outsider,teamB),queue=lead(null,teamA);
        var link=new Link(0,"Synthetic origin");status(403,()->as(s,()->service.link(c,own,link,"denied")));references();
        for(UUID hidden:List.of(other,outside,queue,UUID.randomUUID()))status(404,()->as(s,()->service.link(c,hidden,link,"hidden")));
        linkAllowed=false;status(403,()->as(s,()->service.link(c,own,link,"policy")));linkAllowed=true;
        var r=as(s,()->service.link(c,own,link,"link"));assertThat(as(s,()->service.link(c,own,link,"link"))).isEqualTo(r);
        status(409,()->as(s,()->service.link(c,own,new Link(1,"Synthetic origin"),"duplicate")));
        assertThat(r.json()).doesNotContain(own.toString(),"Synthetic origin");
        assertThat(j.queryForObject("select origin from leads where id=?",String.class,own)).isEqualTo("Original");
        assertThat(as(s,()->service.leads(c,10,null)).items()).extracting(Attribution::origin).containsExactly("Synthetic origin");
        referencesAllowed.clear();status(403,()->as(s,()->service.link(c,own,link,"link")));status(403,()->as(s,()->service.leads(c,10,null)));
    }
    @Test void conversionsCountOnlyExplicitVisibleEvidence(){
        Session s=signIn(seller);UUID c=create(s,"Campaign","create"),l=lead(seller,teamA),other=lead(seller,teamA);references();
        as(s,()->service.link(c,l,new Link(0,"Synthetic origin"),"link"));
        opportunity(l,seller,teamA,"WON");opportunity(l,seller,teamA,"WON");opportunity(l,seller,teamA,"OPEN");opportunity(other,seller,teamA,"WON");
        opportunity(l,peer,teamA,"WON");opportunity(l,outsider,teamB,"WON");
        conversionAllowed=false;status(403,()->as(s,()->service.conversions(c)));conversionAllowed=true;
        assertThat(as(s,()->service.conversions(c))).isEqualTo(new Conversions(1,2));
        referencesAllowed.remove(OPPORTUNITY);status(403,()->as(s,()->service.conversions(c)));referencesAllowed.add(OPPORTUNITY);
        j.update("update leads set assignee_id=? where id=?",peer,l);
        assertThat(as(s,()->service.leads(c,10,null)).items()).isEmpty();assertThat(as(s,()->service.conversions(c))).isEqualTo(new Conversions(0,0));
    }
    @Test void noCrossPortfolioReadOrMutation(){
        Session s=signIn(seller),p=signIn(peer),o=signIn(outsider);UUID c=create(s,"Private","create");references();UUID l=lead(peer,teamA);
        status(404,()->as(p,()->service.get(c)));status(404,()->as(o,()->service.get(c)));status(404,()->as(p,()->service.patch(c,new Patch(0,data("No")),"patch")));
        status(404,()->as(p,()->service.leads(c,10,null)));status(404,()->as(p,()->service.conversions(c)));status(404,()->as(p,()->service.link(c,l,new Link(0,"Synthetic origin"),"link")));
        assertThat(count("select count(*) from audit_events where target_type='CAMPAIGN' and outcome='DENIED' and target_id is not null")).isZero();
    }
    @Test void auditFailureRollsBackLinkAndReceipt(){
        Session s=signIn(seller);UUID c=create(s,"Rollback","create"),l=lead(seller,teamA);references();audit.fail.set(true);
        status(503,()->as(s,()->service.link(c,l,new Link(0,"Synthetic origin"),"link")));
        assertThat(count("select count(*) from campaign_leads")).isZero();assertThat(as(s,()->service.get(c)).version()).isZero();
        assertThat(count("select count(*) from idempotency_records")).isEqualTo(1);assertThat(count("select count(*) from audit_events where target_type='CAMPAIGN' and outcome='FAILURE'")).isEqualTo(1);
        as(s,()->service.link(c,l,new Link(0,"Synthetic origin"),"link"));auth.logout(s.token());status(401,()->as(s,()->service.get(c)));
    }
    @Test void concurrentUpdatesPersistOnlyOne(){
        Session s=signIn(seller);UUID c=create(s,"Concurrent","create");
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);
            java.util.function.Function<String,Callable<Integer>> f=k->()->{go.await();try{as(s,()->service.patch(c,new Patch(0,data(k)),k));return 200;}catch(IdentityException e){return e.status();}};
            var a=pool.submit(f.apply("one"));var b=pool.submit(f.apply("two"));go.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }catch(Exception e){throw new AssertionError(e);}
        assertThat(as(s,()->service.get(c)).version()).isEqualTo(1);
    }
    @Test void persistedGrantRevocationDeniesReplay(){
        Session s=signIn(seller);var c=new Create(data("Replay"),null);as(s,()->service.create(c,"create"));
        j.update("update role_permissions set revoked_at=now() where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",CREATE);
        status(403,()->as(s,()->service.create(c,"create")));assertThat(count("select count(*) from campaigns")).isEqualTo(1);
    }
    @Test void attributionCursorIsBoundToCampaignAndPrincipal(){
        Session s=signIn(seller);UUID c=create(s,"One","one"),other=create(s,"Two","two"),l1=lead(seller,teamA),l2=lead(seller,teamA);references();
        as(s,()->service.link(c,l1,new Link(0,"Synthetic origin"),"l1"));as(s,()->service.link(c,l2,new Link(1,"Synthetic origin"),"l2"));
        var first=as(s,()->service.leads(c,1,null));assertThat(first.items()).hasSize(1);assertThat(first.nextCursor()).isNotNull();
        var second=as(s,()->service.leads(c,1,first.nextCursor()));assertThat(second.items()).hasSize(1);assertThat(second.items().getFirst().leadId()).isNotEqualTo(first.items().getFirst().leadId());
        status(400,()->as(s,()->service.leads(other,1,first.nextCursor())));
    }
    @Test void concurrentSameKeyLinkReturnsOneReceipt() throws Exception {
        Session s=signIn(seller);UUID c=create(s,"Concurrent","create"),l=lead(seller,teamA);references();
        try(var pool=Executors.newFixedThreadPool(2)){
            var go=new CountDownLatch(1);Callable<IdentityPorts.Receipt> f=()->{go.await();return as(s,()->service.link(c,l,new Link(0,"Synthetic origin"),"same"));};
            var a=pool.submit(f);var b=pool.submit(f);go.countDown();assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(b.get(20,TimeUnit.SECONDS));
        }
        assertThat(count("select count(*) from campaign_leads")).isEqualTo(1);assertThat(as(s,()->service.get(c)).version()).isEqualTo(1);
    }
    @Test void httpControllerRealSessionAndCsrf() throws Exception {
        Session s=signIn(seller);var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new CampaignController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var cookie=new Cookie(http.sessionCookieName(),s.token());var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,key()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("name","Private HTTP","channel","TEST_CHANNEL","status","TEST_ACTIVE","startsOn","2026-11-01","endsOn","2026-11-30"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/campaigns").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","http").contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        var good=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/campaigns").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf).header("Idempotency-Key","http").contentType("application/json").content(body);
        var result=mvc.perform(good).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        UUID id=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/campaigns/"+id).cookie(cookie)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }
}

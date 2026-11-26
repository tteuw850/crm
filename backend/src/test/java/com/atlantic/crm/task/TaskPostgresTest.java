package com.atlantic.crm.task;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static com.atlantic.crm.task.TaskModel.*;

@Testcontainers
class TaskPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("task_a322_test");
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="Synthetic-A322-Password",ORIGIN="https://crm.example.test";
    static JdbcTemplate j;static JdbcTransactionManager manager;static Argon2idPasswords passwords;static String hash;
    TaskService service;AuthSessionService auth;AuthLoginService login;AuthIdentitySessions sessions;AuthHttpSecurity http;
    TaskTestDatabase.Audit audit;Set<Operation> approved;boolean linkApproved,assignApproved;
    UUID teamA,teamB,master,supervisor,seller,peer,outsider;
    record Session(UUID user,String token){@Override public String toString(){return "Session[redacted]";}}
    static byte[] secret(){byte[] k=new byte[32];new java.security.SecureRandom().nextBytes(k);return k;}
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/task_a322_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);TaskTestDatabase.create(j);
        passwords=new Argon2idPasswords();hash=passwords.encode(PASSWORD);
    }
    @BeforeEach void reset(){
        j.execute("truncate task_history,tasks,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
        for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"))
            j.update("insert into roles values(?,?,true)",UUID.randomUUID(),role);
        var caps=new ArrayList<String>();for(Operation op:Operation.values())caps.add(TaskPolicy.candidateCapability(op));caps.add("customer.read");
        for(String cap:caps){
            UUID p=UUID.randomUUID();j.update("insert into permissions values(?,?)",p,cap);
            for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"))
                j.update("insert into role_permissions values(?,(select id from roles where code=?),?,null)",UUID.randomUUID(),role,p);
        }
        teamA=team("A");teamB=team("B");master=user("master","MASTER",teamA);supervisor=user("supervisor","SUPERVISOR",teamA);
        seller=user("seller","SELLER_INTERNAL",teamA);peer=user("peer","SELLER_INTERNAL",teamA);outsider=user("outsider","SELLER_EXTERNAL",teamB);
        audit=new TaskTestDatabase.Audit(j);var tx=new AuthTransactions(manager,audit,CLOCK);var repo=new JdbcAuthRepository(j);
        auth=new AuthSessionService(repo,tx,CLOCK);login=new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(CLOCK,secret()),CLOCK);
        http=new AuthHttpSecurity(URI.create(ORIGIN),false,secret(),CLOCK);sessions=new AuthIdentitySessions(auth,http);
        approved=ConcurrentHashMap.newKeySet();approved.addAll(EnumSet.allOf(Operation.class));linkApproved=true;assignApproved=true;
        TaskPolicy policy=new TaskPolicy(){
            public Optional<Grant> grant(Actor a,Operation op){
                Scope scope=switch(a.role()){case "MASTER"->Scope.GLOBAL;case "SUPERVISOR"->Scope.TEAM;default->Scope.OWN;};
                return approved.contains(op)?Optional.of(new Grant(TaskPolicy.candidateCapability(op),scope)):Optional.empty();
            }
            public boolean mayAssign(Actor a,UUID assignee,UUID team){return assignApproved;}
            public boolean mayLinkCustomer(Actor a,UUID customer,UUID assignee,UUID team){return linkApproved;}
        };
        service=new TaskService(new JdbcTaskRepository(j),sessions,policy,new TaskTestDatabase.Receipts(j),audit,new IdentityCursor(secret()),JSON,CLOCK,manager);
    }
    UUID team(String name){UUID id=UUID.randomUUID();j.update("insert into teams values(?,?,true)",id,name);return id;}
    UUID user(String name,String role,UUID team){
        UUID id=UUID.randomUUID();j.update("insert into users values(?,?,?,?,?,'ACTIVE',0,0)",id,name,name+"@example.test",name+"@example.test",hash);
        j.update("insert into user_roles values(?,?,(select id from roles where code=?),null)",UUID.randomUUID(),id,role);
        j.update("insert into team_members values(?,?,?,null)",UUID.randomUUID(),team,id);return id;
    }
    Session signIn(UUID id){String email=j.queryForObject("select email from users where id=?",String.class,id);return new Session(id,login.login(email,PASSWORD,"test-peer").token());}
    <T>T as(Session s,Supplier<T> f){
        var req=new MockHttpServletRequest();req.setCookies(new Cookie(http.sessionCookieName(),s.token()));
        var attrs=new ServletRequestAttributes(req);RequestAttributes old=RequestContextHolder.getRequestAttributes();
        RequestContextHolder.setRequestAttributes(attrs);try{return f.get();}finally{
            attrs.requestCompleted();if(old==null)RequestContextHolder.resetRequestAttributes();else RequestContextHolder.setRequestAttributes(old);}
    }
    Draft draft(UUID assignee,Instant due){
        return new Draft("Revisar documento",null,assignee,Priority.NORMAL,due,null);
    }
    UUID created(Session s,String key){
        var receipt=as(s,()->service.create(draft(s.user(),CLOCK.instant().plusSeconds(3600)),key));
        return UUID.fromString(JSON.readTree(receipt.json()).get("id").asText());
    }
    static void expectStatus(int code,Runnable action){
        assertThat(assertThrows(IdentityException.class,action::run).status()).isEqualTo(code);
    }
    @Test void taskLifecycle(){
        Session s=signIn(seller);UUID task=created(s,"life");
        View first=as(s,()->service.get(task));
        assertThat(first.status()).isEqualTo(Status.OPEN);
        assertThat(first.overdue()).isFalse();
        as(s,()->service.update(task,new Update(0,draft(seller,CLOCK.instant().minusSeconds(60))),"edit"));
        assertThat(as(s,()->service.get(task)).overdue()).isTrue();
        as(s,()->service.transition(task,new Transition(1),Status.COMPLETED,"finish"));
        View result=as(s,()->service.get(task));
        assertThat(result.status()).isEqualTo(Status.COMPLETED);
        assertThat(result.overdue()).isFalse();
        assertThat(result.version()).isEqualTo(2);
        assertThat(as(s,()->service.history(task,10,null)).items()).hasSize(3);
    }
    @Test void deadlineEqualityIsNotOverdue(){
        Session s=signIn(seller);
        var result=as(s,()->service.create(draft(seller,CLOCK.instant()),"boundary"));
        UUID task=UUID.fromString(JSON.readTree(result.json()).get("id").asText());
        assertThat(as(s,()->service.get(task)).overdue()).isFalse();
    }
    @Test void visibilityAndFiltering(){
        Session a=signIn(seller),b=signIn(peer),c=signIn(outsider),lead=signIn(supervisor);
        UUID one=created(a,"a"),two=created(b,"b"),three=created(c,"c");
        Filter all=new Filter(null,null,null,null,null,50,null);
        assertThat(as(a,()->service.list(all)).items()).extracting(View::id).containsExactly(one);
        assertThat(as(lead,()->service.list(all)).items()).extracting(View::id).containsExactlyInAnyOrder(one,two);
        expectStatus(404,()->as(lead,()->service.get(three)));
        expectStatus(404,()->as(b,()->service.get(one)));
        Filter single=new Filter("revisar",Status.OPEN,peer,Priority.NORMAL,false,1,null);
        assertThat(as(lead,()->service.list(single)).items()).extracting(View::id).containsExactly(two);
    }
    @Test void cancellationAndVersionConflict(){
        Session a=signIn(seller);UUID task=created(a,"create");
        as(a,()->service.transition(task,new Transition(0),Status.CANCELLED,"cancel"));
        assertThat(as(a,()->service.get(task)).status()).isEqualTo(Status.CANCELLED);
        expectStatus(409,()->as(a,()->service.update(task,new Update(0,draft(seller,CLOCK.instant())),"old")));
        expectStatus(409,()->as(a,()->service.transition(task,new Transition(1),Status.COMPLETED,"complete")));
    }
    @Test void explicitApprovalIsMandatory(){
        Session a=signIn(master);
        approved.clear();
        expectStatus(403,()->as(a,()->service.create(draft(master,CLOCK.instant()),"create")));
        expectStatus(403,()->as(a,()->service.list(new Filter(null,null,null,null,null,50,null))));
    }
    @Test void concurrentUpdatesOnlyOneVersionWins() throws Exception {
        Session s=signIn(seller);UUID task=created(s,"first");
        try(var pool=Executors.newFixedThreadPool(2)){
            var start=new CountDownLatch(1);
            java.util.function.Function<String,Callable<Integer>> change=title->()->{
                start.await();
                try{as(s,()->service.update(task,new Update(0,new Draft(title,null,seller,Priority.URGENT,CLOCK.instant(),null)),title));return 200;}
                catch(IdentityException e){return e.status();}
            };
            var one=pool.submit(change.apply("One"));var two=pool.submit(change.apply("Two"));start.countDown();
            assertThat(List.of(one.get(20,TimeUnit.SECONDS),two.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(as(s,()->service.get(task)).version()).isEqualTo(1);
    }
    @Test void auditFailureRollsBackMutation(){
        Session s=signIn(seller);audit.fail.set(true);
        expectStatus(503,()->created(s,"rollback"));
        assertThat(j.queryForObject("select count(*) from tasks",Integer.class)).isZero();
        assertThat(j.queryForObject("select count(*) from task_history",Integer.class)).isZero();
        assertThat(j.queryForObject("select count(*) from idempotency_records",Integer.class)).isZero();
        UUID task=created(s,"rollback");
        assertThat(as(s,()->service.get(task)).version()).isZero();
    }
    @Test void identicalCreateReturnsOriginalReceipt(){
        Session s=signIn(seller);UUID first=created(s,"same");
        assertThat(created(s,"same")).isEqualTo(first);
        assertThat(j.queryForObject("select count(*) from tasks",Integer.class)).isEqualTo(1);
    }
    @Test void customerLinkRequiresExplicitApproval(){
        Session s=signIn(seller);UUID customer=UUID.randomUUID();
        j.update("insert into customers(id,kind,name,email,active,owner_user_id,team_id,version,created_at,updated_at) values(?,'PERSON','Fixture',?,true,?,?,0,now(),now())",
            customer,"fixture@example.test",seller,teamA);
        Draft linked=new Draft("Revisar",null,seller,Priority.NORMAL,CLOCK.instant(),customer);
        linkApproved=false;expectStatus(404,()->as(s,()->service.create(linked,"denied")));
        linkApproved=true;
        UUID task=UUID.fromString(JSON.readTree(as(s,()->service.create(linked,"linked")).json()).get("id").asText());
        assertThat(as(s,()->service.get(task)).customerId()).isEqualTo(customer);
        linkApproved=false;
        assertThat(as(s,()->service.get(task)).customerId()).isNull();
        expectStatus(404,()->as(s,()->service.update(task,new Update(0,draft(seller,CLOCK.instant())),"clear")));
    }
    @Test void revocationAndReplayRecheck(){
        Session s=signIn(seller);UUID task=created(s,"create");
        approved.remove(Operation.CREATE);
        expectStatus(403,()->created(s,"create"));
        auth.logout(s.token());
        expectStatus(401,()->as(s,()->service.get(task)));
    }
    @Test void signedPaginationIsBoundToScopeAndFilters(){
        Session s=signIn(seller),other=signIn(peer);
        created(s,"one");created(s,"two");
        Filter first=new Filter(null,null,null,null,null,1,null);
        var page=as(s,()->service.list(first));
        assertThat(page.items()).hasSize(1);assertThat(page.nextCursor()).isNotNull();
        Filter next=new Filter(null,null,null,null,null,1,page.nextCursor());
        assertThat(as(s,()->service.list(next)).items()).hasSize(1);
        expectStatus(400,()->as(other,()->service.list(next)));
        expectStatus(400,()->as(s,()->service.list(new Filter("changed",null,null,null,null,1,page.nextCursor()))));
    }
    @Test void mvcRequiresRealSessionAndCsrf() throws Exception{
        Session s=signIn(seller);var cookie=new Cookie(http.sessionCookieName(),s.token());
        var denials=new ApiDenials(audit,new ApiProblems(JSON),manager,CLOCK);
        var mvc=MockMvcBuilders.standaloneSetup(new TaskController(service)).addFilters(new ApiSessionFilter(sessions,http::validateSessionMutation,denials)).build();
        var authController=new AuthController(login,auth,http,new AuthTransactions(manager,audit,CLOCK),new AuthRateLimiter(CLOCK,secret()));
        var request=new MockHttpServletRequest();request.setCookies(cookie);
        String csrf=authController.csrf(request).getBody().csrfToken();
        String body=JSON.writeValueAsString(Map.of("title","Revisar","assigneeId",seller.toString(),"priority","NORMAL","dueAt",CLOCK.instant().toString()));
        mvc.perform(get("/api/v1/tasks")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/tasks").cookie(cookie).header("Origin",ORIGIN).header("Idempotency-Key","mvc").contentType("application/json").content(body)).andExpect(status().isForbidden());
        var result=mvc.perform(post("/api/v1/tasks").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf)
            .header("Idempotency-Key","mvc").contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn();
        UUID task=UUID.fromString(JSON.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(get("/api/v1/tasks/"+task).cookie(cookie)).andExpect(status().isOk());
        var invalid=new HashMap<String,Object>();invalid.put("expectedVersion",0);invalid.put("status","OPEN");
        mvc.perform(post("/api/v1/tasks/"+task+"/complete").cookie(cookie).header("Origin",ORIGIN).header("X-CSRF-Token",csrf)
            .header("Idempotency-Key","invalid").contentType("application/json").content(JSON.writeValueAsString(invalid))).andExpect(status().isBadRequest());
    }
}

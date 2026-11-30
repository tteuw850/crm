package com.atlantic.crm.equipment;
import com.atlantic.crm.identity.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.equipment.EquipmentModel.*;
import static com.atlantic.crm.equipment.EquipmentPolicy.Operation;
@Testcontainers
class EquipmentPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("equipment_a112_test");
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-27T16:00:00Z"),ZoneOffset.UTC);
    static JdbcTemplate j;
    static JdbcTransactionManager manager;
    EquipmentService service;
    EquipmentTestDatabase.Audit audit;
    final ThreadLocal<IdentityPorts.Principal> principal=new ThreadLocal<>();
    final Set<String> customerApproved=ConcurrentHashMap.newKeySet();
    final Set<Operation> equipmentApproved=ConcurrentHashMap.newKeySet();
    UUID teamA,teamB,master,supervisor,seller,peer,outsider,customerA,customerPeer,customerB;
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/equipment_a112_test"))throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        j=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);EquipmentTestDatabase.create(j);
    }
    @BeforeEach void setupService(){
        j.execute("truncate equipment_receipts,equipment,customer_history,customer_favorites,customers,audit_events,idempotency_records,sessions,team_members,user_roles,role_permissions,permissions,teams,roles,users");
        for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL"))
            j.update("insert into roles values(?,?,true)",UUID.randomUUID(),role);
        for(String capability:List.of("customer.read","customer.update")){
            UUID permission=UUID.randomUUID();
            j.update("insert into permissions values(?,?)",permission,capability);
            for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL"))
                j.update("insert into role_permissions values(?,(select id from roles where code=?),?,null)",UUID.randomUUID(),role,permission);
        }
        teamA=team("A");teamB=team("B");master=user("master","MASTER",teamA);supervisor=user("supervisor","SUPERVISOR",teamA);
        seller=user("seller","SELLER_INTERNAL",teamA);peer=user("peer","SELLER_INTERNAL",teamA);outsider=user("outsider","SELLER_INTERNAL",teamB);
        customerA=customer("seller-customer",seller,teamA);customerPeer=customer("peer-customer",peer,teamA);customerB=customer("outside-customer",outsider,teamB);
        audit=new EquipmentTestDatabase.Audit(j);
        var sessions=new IdentityPorts.Sessions(){
            public IdentityPorts.Principal current(){return principal.get();}
            public void revokeAll(UUID userId,String reason,Instant now){throw new UnsupportedOperationException();}
        };
        service=new EquipmentService(new JdbcEquipmentRepository(j),sessions,
            (r,c,s)->customerApproved.contains(c),(r,s,o)->equipmentApproved.contains(o),new EquipmentTestDatabase.Receipts(j),
            audit,new IdentityCursor(new byte[32]),JsonMapper.builder().build(),CLOCK,manager);
    }
    @AfterEach void clearPrincipal(){principal.remove();customerApproved.clear();equipmentApproved.clear();}
    UUID team(String name){UUID id=UUID.randomUUID();j.update("insert into teams values(?,?,true)",id,name);return id;}
    UUID user(String name,String role,UUID team){
        UUID id=UUID.randomUUID();
        j.update("insert into users values(?,?,?,?,null,'ACTIVE',0,0)",id,name,name+"@example.test",name+"@example.test");
        j.update("insert into user_roles values(?,?,(select id from roles where code=?),null)",UUID.randomUUID(),id,role);
        j.update("insert into team_members values(?,?,?,null)",UUID.randomUUID(),team,id);
        return id;
    }
    UUID customer(String name,UUID owner,UUID team){
        UUID id=UUID.randomUUID();
        j.update("insert into customers values(?,'PERSON',?,?,null,null,'Dores do Indaia','MG',true,?,?,0,?,?)",
            id,name,name+"@example.test",owner,team,Timestamp.from(CLOCK.instant()),Timestamp.from(CLOCK.instant()));
        return id;
    }
    void approveRead(){customerApproved.add("customer.read");equipmentApproved.add(Operation.READ);}
    void approveRegister(){approveRead();customerApproved.add("customer.update");equipmentApproved.add(Operation.REGISTER);}
    <T>T as(UUID user,Supplier<T> action){
        principal.set(new IdentityPorts.Principal(user,0));
        try{return action.get();}finally{principal.remove();}
    }
    int count(String sql,Object...args){return Objects.requireNonNull(j.queryForObject(sql,Integer.class,args));}
    static void status(int expected,Runnable action){assertThat(assertThrows(IdentityException.class,action::run).status()).isEqualTo(expected);}
    @Test void anonymousServiceCallsDeniedAndAudited(){
        var filter=new Filter(null,"M",null,10,null);
        assertThat(assertThrows(IdentityException.class,()->service.search(filter)).status()).isEqualTo(401);
        assertThat(j.queryForObject("select count(*) from audit_events where target_type='EQUIPMENT' and outcome='DENIED' and actor_user_id is null",Integer.class)).isGreaterThanOrEqualTo(1);
    }
    @Test void repositoryRequiresTransactionAndHidesAbsentRows(){
        var repo=new JdbcEquipmentRepository(j);
        var own=new JdbcEquipmentRepository.Access(UUID.randomUUID(),0,"SELLER_INTERNAL",com.atlantic.crm.customer.CustomerPolicy.Scope.OWN,UUID.randomUUID(),Set.of());
        var filter=new Filter(null,"model",null,10,null);
        assertThat(assertThrows(IdentityException.class,()->repo.search(own,filter,null)).status()).isEqualTo(503);
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        tx.executeWithoutResult(st->{
            assertThat(repo.search(own,filter,null)).isEmpty();
            assertThat(assertThrows(IdentityException.class,()->repo.get(own,UUID.randomUUID(),false)).status()).isEqualTo(404);
        });
    }
    @Test void missingCustomerCannotCreateOrphan(){
        var repo=new JdbcEquipmentRepository(j);
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        assertThatThrownBy(()->tx.execute(st->repo.insert(new Register(UUID.randomUUID(),"Synthetic model",null),CLOCK.instant())))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(j.queryForObject("select count(*) from equipment",Integer.class)).isZero();
    }
    @Test void auditFailureRollsBackSuccessAndIndependentFailurePersists(){
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        var id=UUID.randomUUID();
        var success=new IdentityPorts.Event(null,"SYNTHETIC","EQUIPMENT",null,"SUCCESS",null,id,CLOCK.instant(),Map.of());
        audit.fail.set(true);
        assertThatThrownBy(()->tx.executeWithoutResult(st->audit.success(success))).isInstanceOf(IllegalStateException.class);
        assertThat(j.queryForObject("select count(*) from audit_events where correlation_id=?",Integer.class,id)).isZero();
        var failed=new IdentityPorts.Event(null,"SYNTHETIC","EQUIPMENT",null,"FAILURE","TEST_FAILURE",id,CLOCK.instant(),Map.of());
        tx.executeWithoutResult(st->audit.deniedOrFailed(failed));
        assertThat(j.queryForObject("select count(*) from audit_events where correlation_id=? and outcome='FAILURE'",Integer.class,id)).isEqualTo(1);
    }
    @Test void registrationSearchAndDatabaseScopeFollowCurrentCustomerPortfolio(){
        approveRegister();
        UUID own=as(seller,()->service.register(new Register(customerA,"  Falcon Pro  ",null),"own"));
        UUID peerItem=as(peer,()->service.register(new Register(customerPeer,"Falcon Mini","Serial-X"),"peer"));
        UUID outside=as(outsider,()->service.register(new Register(customerB,"Falcon Pro","Serial-X"),"outside"));

        assertThat(as(seller,()->service.get(own)).serial()).isNull();
        status(404,()->as(seller,()->service.get(peerItem)));
        assertThat(as(supervisor,()->service.search(new Filter(null,"FALCON",null,10,null))).items())
            .extracting(View::id).containsExactlyInAnyOrder(own,peerItem);
        assertThat(as(master,()->service.search(new Filter(null,null,"Serial-X",10,null))).items())
            .extracting(View::id).containsExactlyInAnyOrder(peerItem,outside);
        assertThat(as(master,()->service.search(new Filter(null,null,"serial-x",10,null))).items()).isEmpty();
        assertThat(as(seller,()->service.search(new Filter(customerA,null,null,10,null))).items())
            .extracting(View::id).containsExactly(own);
        status(404,()->as(seller,()->service.register(new Register(customerPeer,"Hidden",null),"hidden")));
    }
    @Test void policyPersistedCapabilityAndSessionStateAllRemainRequired(){
        status(403,()->as(seller,()->service.search(new Filter(customerA,null,null,10,null))));
        approveRead();
        assertThat(as(seller,()->service.search(new Filter(customerA,null,null,10,null))).items()).isEmpty();
        customerApproved.add("customer.update");equipmentApproved.add(Operation.REGISTER);
        j.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code='customer.update')",Timestamp.from(CLOCK.instant()));
        status(403,()->as(seller,()->service.register(new Register(customerA,"Denied",null),"denied")));
        j.update("update users set status='DISABLED' where id=?",seller);
        status(401,()->as(seller,()->service.search(new Filter(customerA,null,null,10,null))));
        assertThat(count("select count(*) from equipment")).isZero();
    }
    @Test void persistentReplayIsPrincipalScopedConflictsAndReauthorizes(){
        approveRegister();var data=new Register(customerA,"Replay model","R-1");
        UUID first=as(seller,()->service.register(data,"same-key"));
        assertThat(as(seller,()->service.register(data,"same-key"))).isEqualTo(first);
        status(409,()->as(seller,()->service.register(new Register(customerA,"Changed model","R-1"),"same-key")));
        UUID second=as(supervisor,()->service.register(data,"same-key"));
        assertThat(second).isNotEqualTo(first);
        assertThat(count("select count(*) from equipment")).isEqualTo(2);
        assertThat(count("select count(*) from equipment_receipts")).isEqualTo(2);
        assertThat(count("select count(*) from audit_events where target_type='EQUIPMENT' and outcome='SUCCESS'")).isEqualTo(2);

        j.update("update customers set owner_user_id=? where id=?",peer,customerA);
        status(404,()->as(seller,()->service.register(data,"same-key")));
        assertThat(count("select count(*) from equipment")).isEqualTo(2);
    }
    @Test void registrationAuditFailureRollsBackEquipmentReceiptAndSuccess(){
        approveRegister();audit.fail.set(true);
        status(503,()->as(seller,()->service.register(new Register(customerA,"Rollback model",null),"rollback")));
        assertThat(count("select count(*) from equipment")).isZero();
        assertThat(count("select count(*) from equipment_receipts")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='EQUIPMENT' and outcome='SUCCESS'")).isZero();
        assertThat(count("select count(*) from audit_events where target_type='EQUIPMENT' and outcome='FAILURE'")).isEqualTo(1);
        as(seller,()->service.register(new Register(customerA,"Rollback model",null),"rollback"));
        assertThat(count("select count(*) from equipment")).isEqualTo(1);
    }
    @Test void cursorIsBoundToPrincipalAndFiltersAndInactiveCustomersStayHidden(){
        approveRegister();
        UUID one=as(seller,()->service.register(new Register(customerA,"Cursor one",null),"one"));
        UUID two=as(seller,()->service.register(new Register(customerA,"Cursor two",null),"two"));
        var first=as(seller,()->service.search(new Filter(null,"cursor",null,1,null)));
        assertThat(first.items()).hasSize(1);assertThat(first.nextCursor()).isNotBlank();
        var second=as(seller,()->service.search(new Filter(null,"cursor",null,1,first.nextCursor())));
        assertThat(List.of(first.items().getFirst().id(),second.items().getFirst().id())).containsExactlyInAnyOrder(one,two);
        status(400,()->as(peer,()->service.search(new Filter(null,"cursor",null,1,first.nextCursor()))));
        status(400,()->as(seller,()->service.search(new Filter(null,"different",null,1,first.nextCursor()))));
        j.update("update customers set active=false where id=?",customerA);
        status(404,()->as(seller,()->service.get(one)));
        assertThat(as(master,()->service.search(new Filter(null,"cursor",null,10,null))).items()).isEmpty();
    }
    @Test void concurrentSameKeyRegistrationHasOnePersistentEffect() throws Exception {
        approveRegister();var data=new Register(customerA,"Concurrent model","C-1");
        try(var pool=Executors.newFixedThreadPool(2)){
            var start=new CountDownLatch(1);
            Callable<UUID> register=()->{start.await();return as(seller,()->service.register(data,"parallel"));};
            var a=pool.submit(register);var b=pool.submit(register);start.countDown();
            assertThat(b.get(20,TimeUnit.SECONDS)).isEqualTo(a.get(20,TimeUnit.SECONDS));
        }
        assertThat(count("select count(*) from equipment")).isEqualTo(1);
        assertThat(count("select count(*) from equipment_receipts")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where target_type='EQUIPMENT' and outcome='SUCCESS'")).isEqualTo(1);
    }
}

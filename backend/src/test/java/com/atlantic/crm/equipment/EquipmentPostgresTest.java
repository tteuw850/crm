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
        audit=new EquipmentTestDatabase.Audit(j);
        var sessions=new IdentityPorts.Sessions(){
            public IdentityPorts.Principal current(){return principal.get();}
            public void revokeAll(UUID userId,String reason,Instant now){throw new UnsupportedOperationException();}
        };
        service=new EquipmentService(new JdbcEquipmentRepository(j),sessions,
            (r,c,s)->false,(r,s,o)->false,new EquipmentTestDatabase.Receipts(j),
            audit,new IdentityCursor(new byte[32]),JsonMapper.builder().build(),CLOCK,manager);
    }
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
}

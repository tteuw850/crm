package com.atlantic.crm.identity;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.SecureRandom;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.atlantic.crm.identity.IdentityDtos.*;
import static com.atlantic.crm.identity.IdentityPorts.*;

@Testcontainers
class IdentityPostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("identity_a103_test");
    static LocalContainerEntityManagerFactoryBean factory;
    static IdentityTestDatabase store;
    static IdentityService service;
    static final JsonMapper JSON=JsonMapper.builder().build();
    IdentityTestDatabase.Fixture master;

    @BeforeAll static void setup() {
        // Never read application.yml, CRM_DB_URL or an external datasource.
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/identity_a103_test"))
            throw new IllegalStateException("Disposable test database required");
        DriverManagerDataSource ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        store=new IdentityTestDatabase(new JdbcTemplate(ds)); store.schema();
        factory=new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds); factory.setPackagesToScan("com.atlantic.crm.identity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.jdbc.time_zone","UTC"));
        factory.afterPropertiesSet();
        JpaTransactionManager tm=new JpaTransactionManager(Objects.requireNonNull(factory.getObject()));
        tm.setDataSource(ds); tm.afterPropertiesSet();
        byte[] key=new byte[32]; new SecureRandom().nextBytes(key);
        service=new IdentityService(new JpaIdentityRepository(SharedEntityManagerCreator.createSharedEntityManager(factory.getObject())),
            store,store,store,new IdentityCursor(key),Clock.fixed(IdentityTestDatabase.NOW,ZoneOffset.UTC),JSON,tm);
    }
    @AfterAll static void close() { if(factory!=null) factory.destroy(); }
    @BeforeEach void reset() { store.reset(); master=store.fixture(RoleCode.MASTER,UserStatus.ACTIVE); store.as(master); }
    private static UUID id(Receipt r) { return UUID.fromString(JSON.readTree(r.json()).get("id").asText()); }
    private static void denied(int status,Runnable action) {
        IdentityException e=assertThrows(IdentityException.class,action::run); assertThat(e.status()).isEqualTo(status);
    }
    private static UserFilter filter() { return new UserFilter(null,null,null,50,null); }
    private static UUID newUser(String email,String key) {
        return id(service.createUser(new CreateUser("Synthetic",email,RoleCode.SELLER_INTERNAL,List.of()),key));
    }

    @Test void createPendingWithoutSecretAndNormalizedUniqueEmail() {
        UUID u=newUser(" Person@Example.Test ","create");
        UserView view=service.user(u);
        assertThat(view.status()).isEqualTo(UserStatus.PENDING_ACTIVATION);
        assertThat(view.email()).isEqualTo("person@example.test");
        assertThat(view.roleCode()).isEqualTo("SELLER_INTERNAL");
        assertThat(view.version()).isZero();
        assertThat(store.count("select count(*) from users where id=? and password_hash is null",u)).isEqualTo(1);
        assertThat(store.count("select count(*) from sessions where user_id=?",u)).isZero();
        denied(409,()->newUser("PERSON@example.test","duplicate"));
        assertThat(store.count("select count(*) from audit_events where outcome='DENIED'")).isEqualTo(1);
    }
    @Test void lifecycleDoesNotAllowGenericActivation() {
        UUID u=newUser("lifecycle@example.test","c");
        denied(409,()->service.patchUser(u,new PatchUser(0,null,UserStatus.ACTIVE),"activate"));
        service.patchUser(u,new PatchUser(0,null,UserStatus.DISABLED),"disable");
        assertThat(service.user(u).status()).isEqualTo(UserStatus.DISABLED);
        service.patchUser(u,new PatchUser(1,null,UserStatus.PENDING_ACTIVATION),"reprovision");
        assertThat(service.user(u).status()).isEqualTo(UserStatus.PENDING_ACTIVATION);
        assertThat(service.user(u).version()).isEqualTo(2);
    }
    @Test void roleSwapRetiresOldLinkAndKeepsOneActive() {
        UUID u=newUser("role@example.test","c");
        service.assignRole(u,new AssignRole(0,RoleCode.SELLER_EXTERNAL),"role");
        assertThat(service.user(u).roleCode()).isEqualTo("SELLER_EXTERNAL");
        assertThat(store.count("select count(*) from user_roles where user_id=? and revoked_at is null",u)).isEqualTo(1);
        assertThat(store.count("select count(*) from user_roles where user_id=? and revoked_at is not null",u)).isEqualTo(1);
        assertThat(service.user(u).version()).isEqualTo(1);
        assertThat(store.count("select count(*) from users where id=? and authz_version=1",u)).isEqualTo(1);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->store.jdbc.update(
            "insert into user_roles values (?,?,?,?,null,null,null)",UUID.randomUUID(),u,store.roleId(RoleCode.MASTER),IdentityTestDatabase.ts(IdentityTestDatabase.NOW)));
    }
    @Test void idempotencyReplayBeforeVersionAndConflictOnNewKey() {
        UUID u=newUser("version@example.test","c");
        var first=service.patchUser(u,new PatchUser(0,"Changed",null),"p1");
        service.patchUser(u,new PatchUser(1,"Later",null),"p2");
        assertThat(service.patchUser(u,new PatchUser(0,"Changed",null),"p1")).isEqualTo(first);
        denied(409,()->service.patchUser(u,new PatchUser(0,"Different",null),"p1"));
        denied(409,()->service.patchUser(u,new PatchUser(0,"Changed",null),"p3"));
        assertThat(service.user(u).version()).isEqualTo(2);
        assertThat(store.count("select count(*) from audit_events where outcome='SUCCESS'")).isEqualTo(3);
    }
    @Test void rollbackPreservesFailureNotReceiptOrSuccess() {
        store.failSuccess.set(true);
        denied(503,()->newUser("rollback@example.test","retry"));
        assertThat(store.count("select count(*) from users where email_normalized='rollback@example.test'")).isZero();
        assertThat(store.count("select count(*) from test_receipts")).isZero();
        assertThat(store.count("select count(*) from audit_events where outcome='SUCCESS'")).isZero();
        assertThat(store.count("select count(*) from audit_events where outcome='FAILURE'")).isEqualTo(1);
        newUser("rollback@example.test","retry");
        assertThat(store.count("select count(*) from test_receipts")).isEqualTo(1);
    }
    @Test void deniedAndRevokedSessionsNeverReplay() {
        var input=new CreateUser("Synthetic","replay@example.test",null,List.of());
        service.createUser(input,"same");
        store.jdbc.update("update role_permissions set revoked_at=? where permission_id=(select id from permissions where code='identity.user.manage')",
            IdentityTestDatabase.ts(IdentityTestDatabase.NOW));
        denied(403,()->service.createUser(input,"same"));
        store.jdbc.update("update sessions set revoked_at=? where id=?",IdentityTestDatabase.ts(IdentityTestDatabase.NOW),master.sessionId());
        denied(401,()->service.createUser(input,"same"));
        assertThat(store.count("select count(*) from users where email_normalized='replay@example.test'")).isEqualTo(1);
    }
    @Test void nonMasterCannotReadOrManageOtherResources() {
        UUID target=newUser("target@example.test","c");
        var seller=store.fixture(RoleCode.SELLER_INTERNAL,UserStatus.ACTIVE); store.as(seller);
        denied(403,()->service.users(filter()));
        denied(404,()->service.user(target));
        denied(404,()->service.patchUser(target,new PatchUser(0,"Denied",null),"x"));
        assertThat(store.count("select count(*) from audit_events where outcome='DENIED' and target_id is null")).isEqualTo(3);
        assertThat(store.count("select count(*) from audit_events where outcome='DENIED' and action like ?","%"+target+"%")).isZero();
    }
    @Test void pendingDisabledAndStaleAuthzCannotAuthenticate() {
        store.as(store.fixture(RoleCode.MASTER,UserStatus.PENDING_ACTIVATION));
        denied(401,()->service.users(filter()));
        store.as(store.fixture(RoleCode.MASTER,UserStatus.DISABLED));
        denied(401,()->service.users(filter()));
        store.as(master); store.jdbc.update("update users set authz_version=1 where id=?",master.userId());
        denied(401,()->service.users(filter()));
        store.session.remove(); denied(401,()->service.users(filter()));
    }
    @Test void lastMasterProtectedFromDisableAndRoleChange() {
        denied(409,()->service.patchUser(master.userId(),new PatchUser(0,null,UserStatus.DISABLED),"last"));
        denied(409,()->service.assignRole(master.userId(),new AssignRole(0,RoleCode.SELLER_INTERNAL),"role"));
        assertThat(service.user(master.userId()).status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(service.user(master.userId()).roleCode()).isEqualTo("MASTER");
    }
    @Test void concurrentMasterRemovalPreservesOne() throws Exception {
        var other=store.fixture(RoleCode.MASTER,UserStatus.ACTIVE);
        CountDownLatch ready=new CountDownLatch(2), start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            java.util.function.Function<IdentityTestDatabase.Fixture,Callable<Integer>> job=f->()->{
                store.as(f); ready.countDown(); if(!start.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("barrier");
                try { return service.patchUser(f.userId(),new PatchUser(0,null,UserStatus.DISABLED),"self-disable").status(); }
                catch(IdentityException e) { return e.status(); } finally { store.session.remove(); }
            };
            var a=pool.submit(job.apply(master)); var b=pool.submit(job.apply(other));
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue(); start.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(store.count("select count(*) from users where status='ACTIVE'")).isEqualTo(1);
    }
    @Test void teamsMembershipHistoryAndSellerCrud() {
        UUID u=newUser("seller@example.test","c");
        UUID t=id(service.createTeam(new CreateTeam("Equipe A"),"team"));
        UUID t2=id(service.createTeam(new CreateTeam("Equipe B"),"team2"));
        service.setMembers(t,new SetMembers(0,List.of(u)),"members");
        assertThat(service.user(u).teamIds()).containsExactly(t);
        denied(409,()->service.setMembers(t2,new SetMembers(0,List.of(u)),"pending-multi"));
        service.setMembers(t,new SetMembers(1,List.of()),"remove");
        assertThat(store.count("select count(*) from team_members where user_id=? and left_at is not null",u)).isEqualTo(1);
        service.patchTeam(t,new PatchTeam(2,"Equipe A nova",false),"team-patch");
        assertThat(service.teams(50,null).items()).anySatisfy(v->{assertThat(v.id()).isEqualTo(t);assertThat(v.active()).isFalse();});
        UUID seller=id(service.createSeller(new CreateSeller(u,SellerType.INTERNAL),"seller"));
        denied(409,()->service.createSeller(new CreateSeller(u,SellerType.INTERNAL),"duplicate-seller"));
        service.patchSeller(seller,new PatchSeller(0,SellerType.EXTERNAL,true,null),"seller-patch");
        SellerView s=service.sellers(50,null).items().getFirst();
        assertThat(s.type()).isEqualTo(SellerType.EXTERNAL); assertThat(s.active()).isTrue();
        assertThat(s.routingStatus()).isEqualTo(RoutingStatus.NOT_APPLICABLE);
        denied(409,()->service.patchSeller(seller,new PatchSeller(1,null,null,RoutingStatus.PARTICIPATING),"pending-routing"));
    }
    @Test void pagingBindsCursorToFilterAndPrincipal() {
        newUser("page1@example.test","c1"); newUser("page2@example.test","c2");
        Page<UserView> first=service.users(new UserFilter(null,null,null,1,null));
        assertThat(first.nextCursor()).isNotNull();
        Page<UserView> second=service.users(new UserFilter(null,null,null,1,first.nextCursor()));
        assertThat(second.items().getFirst().id()).isNotEqualTo(first.items().getFirst().id());
        denied(400,()->service.users(new UserFilter(UserStatus.ACTIVE,null,null,1,first.nextCursor())));
        store.as(store.fixture(RoleCode.MASTER,UserStatus.ACTIVE));
        denied(400,()->service.users(new UserFilter(null,null,null,1,first.nextCursor())));
    }
    @Test void administrativeRevocationInvalidatesSession() {
        var other=store.fixture(RoleCode.MASTER,UserStatus.ACTIVE);
        assertThat(service.revokeSessions(other.userId(),new RevokeSessions("Synthetic reason"),"revoke").status()).isEqualTo(204);
        assertThat(store.count("select count(*) from audit_events where outcome='SUCCESS' and reason_code='ADMIN_REVOKE' and metadata->>'reason'='Synthetic reason'")).isEqualTo(1);
        assertThat(store.count("select count(*) from sessions where user_id=? and revoked_at is not null",other.userId())).isEqualTo(1);
        store.as(other); denied(401,()->service.users(filter()));
    }
    @Test void httpContractAndUnknownFields() throws Exception {
        MockMvc mvc=MockMvcBuilders.standaloneSetup(new IdentityController(service)).build();
        mvc.perform(post("/api/v1/users").contentType("application/json").header("Idempotency-Key","http")
            .content("{\"name\":\"Synthetic\",\"email\":\"http@example.test\",\"teamIds\":[]}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING_ACTIVATION"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(post("/api/v1/users").contentType("application/json").header("Idempotency-Key","http-invalid")
            .content("{\"name\":\"Synthetic\",\"email\":\"other@example.test\",\"teamIds\":[],\"passwordHash\":\"x\"}"))
            .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(get("/api/v1/roles")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4));
        store.session.remove(); mvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
    }

    @Test void createWithTeamRequiresExtraCapabilitiesAndUpdatesTeamVersion() {
        UUID team=id(service.createTeam(new CreateTeam("Team synthetic"),"t"));
        UUID u=id(service.createUser(new CreateUser("Synthetic","team-user@example.test",null,List.of(team)),"user"));
        assertThat(service.user(u).teamIds()).containsExactly(team);
        assertThat(service.user(u).roleCode()).isNull();
        assertThat(service.teams(50,null).items().getFirst().version()).isEqualTo(1);
        assertThat(service.users(new UserFilter(UserStatus.PENDING_ACTIVATION,team,"TEAM-USER",50,null)).items())
            .extracting(UserView::id).containsExactly(u);
        store.jdbc.update("update role_permissions set revoked_at=? where permission_id=(select id from permissions where code='identity.role.assign')",
            IdentityTestDatabase.ts(IdentityTestDatabase.NOW));
        denied(403,()->service.createUser(new CreateUser("Synthetic","extra@example.test",RoleCode.MASTER,List.of()),"extra"));
        assertThat(store.count("select count(*) from users where email_normalized='extra@example.test'")).isZero();
    }
    @Test void partialMembershipMutationRollsBackAndAuditsDenial() {
        UUID one=newUser("first@example.test","a"), two=newUser("second@example.test","b");
        List<UUID> ids=IdentityInput.ids(List.of(one,two)); UUID first=ids.getFirst(), second=ids.getLast();
        UUID t1=id(service.createTeam(new CreateTeam("First team"),"t1"));
        UUID t2=id(service.createTeam(new CreateTeam("Second team"),"t2"));
        service.setMembers(t2,new SetMembers(0,List.of(second)),"existing");
        long before=service.user(first).version();
        denied(409,()->service.setMembers(t1,new SetMembers(0,ids),"batch"));
        assertThat(service.user(first).teamIds()).isEmpty();
        assertThat(service.user(first).version()).isEqualTo(before);
        assertThat(store.count("select count(*) from team_members where team_id=?",t1)).isZero();
        assertThat(store.count("select count(*) from test_receipts where idem_key='batch'")).isZero();
        assertThat(store.count("select count(*) from audit_events where outcome='DENIED' and reason_code='MULTI_TEAM_PENDING'")).isEqualTo(1);
    }
    @Test void sameIdempotencyKeyIsScopedToCanonicalResource() {
        UUID first=newUser("scope1@example.test","a"), second=newUser("scope2@example.test","b");
        service.patchUser(first,new PatchUser(0,"Renamed",null),"same-key");
        service.patchUser(second,new PatchUser(0,"Renamed",null),"same-key");
        assertThat(service.user(first).version()).isEqualTo(1);
        assertThat(service.user(second).version()).isEqualTo(1);
        assertThat(store.count("select count(*) from test_receipts where idem_key='same-key'")).isEqualTo(2);
    }
    @Test void nonMasterEvenWithAccidentalCapabilityCannotAccessPendingCommercialScope() {
        UUID target=newUser("scope@example.test","c");
        var seller=store.fixture(RoleCode.SELLER_INTERNAL,UserStatus.ACTIVE);
        UUID permission=store.jdbc.queryForObject("select id from permissions where code='identity.user.read'",UUID.class);
        store.jdbc.update("insert into role_permissions values (?,?,?,?,null)",UUID.randomUUID(),store.roleId(RoleCode.SELLER_INTERNAL),
            permission,IdentityTestDatabase.ts(IdentityTestDatabase.NOW));
        store.as(seller); denied(404,()->service.user(target)); denied(403,()->service.users(filter()));
    }
}

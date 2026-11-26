package com.atlantic.crm.auth;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import com.atlantic.crm.identity.IdentityPorts;

/** Test only. Reuses A103's entity mappings to generate identity tables on the disposable container. */
@Testcontainers
abstract class AuthPostgresFixture {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("auth_a104_test");
    static LocalContainerEntityManagerFactoryBean factory;
    static JpaTransactionManager manager;
    static JdbcTemplate jdbc;
    static JdbcAuthRepository repo;
    AuthUnitTest.MutableClock clock;
    AuthTransactions tx;
    AuthSessionService sessions;
    AtomicBoolean failSuccess;
    static final String SESSION_FIXTURE_PHC="$argon2id$v=19$m=65536,t=3,p=1$"+
        Base64.getEncoder().withoutPadding().encodeToString(new byte[16])+"$"+
        Base64.getEncoder().withoutPadding().encodeToString(new byte[32]);

    @BeforeAll static void createSchema() {
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/auth_a104_test"))
            throw new IllegalStateException("Disposable test database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        factory=new LocalContainerEntityManagerFactoryBean(); factory.setDataSource(ds);
        factory.setPackagesToScan("com.atlantic.crm.identity","com.atlantic.crm.auth");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","create","hibernate.jdbc.time_zone","UTC"));
        factory.afterPropertiesSet();
        manager=new JpaTransactionManager(Objects.requireNonNull(factory.getObject())); manager.setDataSource(ds); manager.afterPropertiesSet();
        jdbc=new JdbcTemplate(ds); repo=new JdbcAuthRepository(jdbc);
        jdbc.execute("""
            create unique index a104_test_one_role on user_roles(user_id) where revoked_at is null;
            alter table sessions add foreign key(user_id) references users(id);
            alter table sessions add check(octet_length(token_hash)=32 and idle_expires_at<=absolute_expires_at and token_version>=0);
            create table audit_events(id uuid primary key, actor_id uuid, action text not null, target_id uuid, outcome text not null,
               reason_code text, correlation_id uuid not null, created_at timestamptz not null);
            """);
    }
    @AfterAll static void close() { if(factory!=null) factory.destroy(); }
    @BeforeEach void reset() {
        jdbc.execute("truncate audit_events,sessions,team_members,seller_profiles,user_roles,role_permissions,permissions,teams,roles,users");
        clock=new AuthUnitTest.MutableClock(); failSuccess=new AtomicBoolean();
        tx=new AuthTransactions(manager,new IdentityPorts.Audit() {
            @Override public void success(IdentityPorts.Event e) { record(e); if(failSuccess.getAndSet(false)) throw new IllegalStateException("synthetic rollback"); }
            @Override public void deniedOrFailed(IdentityPorts.Event e) { record(e); }
            private void record(IdentityPorts.Event e) {
                jdbc.update("insert into audit_events values (?,?,?,?,?,?,?,?)",UUID.randomUUID(),e.actorId(),e.action(),e.targetId(),
                    e.outcome(),e.reasonCode(),e.correlationId(),java.sql.Timestamp.from(e.at()));
            }
        },clock);
        sessions=new AuthSessionService(repo,tx,clock);
        for(String role:JdbcAuthRepository.ROLE_CODES) {
            jdbc.update("insert into roles(id,code,name,active,version,created_at,updated_at) values (?,?,?,true,0,?,?)",
                UUID.randomUUID(),role,role,ts(),ts());
        }
        for(String code:JdbcAuthRepository.OWN) {
            UUID permission=UUID.randomUUID();
            jdbc.update("insert into permissions(id,code,description) values (?,?,?)",permission,code,code);
            for(String role:JdbcAuthRepository.ROLE_CODES) grant(role,permission);
        }
        for(String code:JdbcAuthRepository.ADMIN) {
            UUID permission=UUID.randomUUID();
            jdbc.update("insert into permissions(id,code,description) values (?,?,?)",permission,code,code); grant("MASTER",permission);
        }
    }
    void grant(String role,UUID permission) {
        UUID id=jdbc.queryForObject("select id from roles where code=?",UUID.class,role);
        jdbc.update("insert into role_permissions(id,role_id,permission_id,granted_at) values (?,?,?,?)",UUID.randomUUID(),id,permission,ts());
    }
    UUID account(String email,String status,String role,String hash) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into users(id,name,email,email_normalized,password_hash,status,authz_version,version,created_at,updated_at) values (?,?,?,?,?,?,0,0,?,?)",
            id,"Synthetic",email,email,hash,status,ts(),ts());
        if(role!=null) jdbc.update("insert into user_roles(id,user_id,role_id,granted_at) values (?,?,(select id from roles where code=?),?)",
            UUID.randomUUID(),id,role,ts());
        return id;
    }
    record Fixture(UUID user,UUID id,String token) { @Override public String toString() { return "Fixture[redacted]"; } }
    Fixture fixture(UUID user) {
        String token=AuthSecrets.token(); UUID id=UUID.randomUUID();
        // Direct synthetic session fixture; never a production authentication path.
        new TransactionTemplate(manager).executeWithoutResult(st->{
            AuthSessionEntity s=new AuthSessionEntity(); s.id=id; s.userId=user; s.tokenHash=AuthSecrets.tokenHash(token);
            s.authzVersion=0; s.createdAt=clock.instant(); s.lastSeenAt=s.createdAt;
            s.idleExpiresAt=s.createdAt.plus(AuthSessionService.IDLE); s.absoluteExpiresAt=s.createdAt.plus(AuthSessionService.ABSOLUTE); repo.insert(s);
        });
        return new Fixture(user,id,token);
    }
    java.sql.Timestamp ts() { return java.sql.Timestamp.from(clock.instant()); }
    int count(String sql,Object... args) { return Objects.requireNonNull(jdbc.queryForObject(sql,Integer.class,args)); }
}

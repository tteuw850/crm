package com.atlantic.crm.routing;

import java.time.Instant;
import java.util.UUID;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataAccessException;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Disposable privilege fixture, not an operational schema or a grant to a CRM human. */
@Testcontainers
class RoutingTechnicalAuditPrivilegesTest {
    @Container static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:17-alpine")
        .withDatabaseName("crm_worker_audit_disposable");
    static DriverManagerDataSource ds;
    static JdbcTemplate jdbc;
    static TransactionTemplate tx;
    static JdbcRoutingTechnicalAudit audit;
    static final String ROLE = "crm_fixture_audit_writer";
    @BeforeAll static void setup() {
        assertTrue(DB.isRunning());
        assertNotEquals(5434, DB.getMappedPort(5432));
        assertTrue(DB.getJdbcUrl().split("[?]", 2)[0].endsWith("/crm_worker_audit_disposable"));
        ds = new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        audit = new JdbcRoutingTechnicalAudit(jdbc, JsonMapper.builder().build());
        jdbc.execute("""
            create table audit_events (
                id uuid primary key, actor_user_id uuid, actor_type text not null,
                action text not null, target_type text not null, target_id uuid,
                outcome text not null, reason_code text, correlation_id uuid not null,
                created_at timestamptz not null, metadata jsonb not null,
                check (actor_type in ('HUMAN','ANONYMOUS','TECHNICAL')),
                check (actor_type <> 'TECHNICAL' or actor_user_id is null)
            )
            """);
        jdbc.execute("create table unrelated_fixture (id uuid primary key)");
        jdbc.execute("create role " + ROLE + " nologin nosuperuser nocreatedb nocreaterole noinherit");
        jdbc.execute("grant usage on schema public to " + ROLE);
        jdbc.execute("grant insert on audit_events to " + ROLE);
    }
    @BeforeEach void reset() { jdbc.execute("truncate audit_events"); }
    private RoutingTechnicalAccess.TechnicalAudit event(RoutingLifecycle.Outcome outcome) {
        return new RoutingTechnicalAccess.TechnicalAudit("TECHNICAL", "routing-worker", 7L,
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            Instant.parse("2026-11-30T12:00:00Z"), outcome);
    }
    private void restricted(Runnable action) {
        tx.executeWithoutResult(status -> {
            jdbc.execute("set local role " + ROLE);
            assertEquals(ROLE, jdbc.queryForObject("select current_user", String.class));
            action.run();
        });
    }
    @Test void insertOnlyRoleCanAppendSanitizedTechnicalAudit() {
        var e = event(RoutingLifecycle.Outcome.EXPIRED);
        restricted(() -> audit.append(e));
        var row = jdbc.queryForMap("""
            select actor_user_id, actor_type, action, target_type, target_id, outcome,
                   metadata->>'actorCode' as actor_code, metadata->>'grantVersion' as grant_version,
                   metadata->>'teamId' as team_id, metadata->>'episodeId' as episode_id,
                   metadata->>'routingOutcome' as routing_outcome
            from audit_events
            """);
        assertNull(row.get("actor_user_id"));
        assertEquals("TECHNICAL", row.get("actor_type"));
        assertEquals("ROUTING_WORKER_PROCESS", row.get("action"));
        assertEquals("CONVERSATION", row.get("target_type"));
        assertEquals(e.conversationId(), row.get("target_id"));
        assertEquals("SUCCESS", row.get("outcome"));
        assertEquals("routing-worker", row.get("actor_code"));
        assertEquals("7", row.get("grant_version"));
        assertEquals(e.teamId().toString(), row.get("team_id"));
        assertEquals(e.episodeId().toString(), row.get("episode_id"));
        assertEquals("EXPIRED", row.get("routing_outcome"));
        assertEquals(5, jdbc.queryForObject("select count(*) from audit_events cross join lateral jsonb_object_keys(metadata)", Integer.class));
    }
    @Test void fixtureWriterCannotReadRewriteDeleteOrTruncateAuditOrReadUnrelatedTable() {
        restricted(() -> audit.append(event(RoutingLifecycle.Outcome.EXPIRED)));
        for (String sql : new String[]{
            "select * from audit_events", "update audit_events set outcome='FAILURE'",
            "delete from audit_events", "truncate audit_events", "select * from unrelated_fixture"
        }) {
            var ex = assertThrows(DataAccessException.class, () -> restricted(() -> {
                if (sql.startsWith("select")) jdbc.queryForList(sql); else jdbc.execute(sql);
            }));
            Throwable cause = ex;
            while (cause != null && !(cause instanceof java.sql.SQLException)) cause = cause.getCause();
            assertNotNull(cause);
            assertEquals("42501", ((java.sql.SQLException)cause).getSQLState());
        }
        assertEquals(1, jdbc.queryForObject("select count(*) from audit_events", Integer.class));
    }
    @Test void auditRequiresItsOwnDataSourceTransactionAndRejectsBlockedOutcome() {
        var e = event(RoutingLifecycle.Outcome.EXPIRED);
        assertThrows(IllegalStateException.class, () -> audit.append(e));
        var other = new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        var otherTx = new TransactionTemplate(new DataSourceTransactionManager(other));
        assertThrows(IllegalStateException.class, () -> otherTx.executeWithoutResult(s -> audit.append(e)));
        assertThrows(IllegalArgumentException.class, () -> restricted(() -> audit.append(event(RoutingLifecycle.Outcome.BLOCKED))));
        assertEquals(0, jdbc.queryForObject("select count(*) from audit_events", Integer.class));
    }
    @Test void transactionRollbackRemovesTechnicalAudit() {
        assertThrows(IllegalStateException.class, () -> restricted(() -> {
            audit.append(event(RoutingLifecycle.Outcome.EXPIRED));
            throw new IllegalStateException("synthetic rollback");
        }));
        assertEquals(0, jdbc.queryForObject("select count(*) from audit_events", Integer.class));
    }
}

package com.atlantic.crm.routing;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Candidate persisted authority for the fixed technical identity. No session or human UUID.
 * Writers of grants and team links must hold the same identity invariant lock and increment version. */
public final class JdbcRoutingTechnicalAuthority implements RoutingTechnicalAccess.Authority {
    private final JdbcTemplate jdbc;
    public JdbcRoutingTechnicalAuthority(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    private record Base(long version,boolean active,boolean scan,boolean process){}
    @Override public Optional<RoutingTechnicalAccess.Grant> current(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("ROUTING_TECHNICAL_TRANSACTION_REQUIRED");
        // This row is the shared serialization lock, not an authorization or human principal.
        if(jdbc.queryForList("select id from roles where code='MASTER' and active for update",UUID.class).size()!=1)
            throw new IllegalStateException("IDENTITY_DEPENDENCY_UNAVAILABLE");
        var b=jdbc.query("select version,active,may_scan,may_process from routing_worker_grants where identity_code=? for share",
            (r,n)->new Base(r.getLong(1),r.getBoolean(2),r.getBoolean(3),r.getBoolean(4)),RoutingTechnicalAccess.IDENTITY);
        if(b.size()!=1)return Optional.empty();
        var base=b.getFirst();Set<String> caps=new HashSet<>();
        if(base.scan())caps.add(RoutingTechnicalAccess.SCAN);
        if(base.process())caps.add(RoutingTechnicalAccess.PROCESS);
        var teams=Set.copyOf(jdbc.queryForList("""
            select g.team_id from routing_worker_teams g join teams t on t.id=g.team_id and t.active
            where g.identity_code=? and g.revoked_at is null for share of g,t
            """,UUID.class,RoutingTechnicalAccess.IDENTITY));
        return Optional.of(new RoutingTechnicalAccess.Grant(RoutingTechnicalAccess.IDENTITY,base.version(),base.active(),caps,teams));
    }
}

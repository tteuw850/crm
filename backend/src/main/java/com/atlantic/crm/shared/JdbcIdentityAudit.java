package com.atlantic.crm.shared;

import com.atlantic.crm.identity.IdentityPorts;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/** Append-only audit; caller owns the success or independent denial transaction. */
public final class JdbcIdentityAudit implements IdentityPorts.Audit {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcIdentityAudit(JdbcTemplate jdbc,ObjectMapper json) {
        this.jdbc=Objects.requireNonNull(jdbc); this.json=Objects.requireNonNull(json);
    }
    @Override public void success(IdentityPorts.Event e) {
        if(!"SUCCESS".equals(e.outcome())) throw new IllegalArgumentException("Success outcome required");
        write(e);
    }
    @Override public void deniedOrFailed(IdentityPorts.Event e) {
        if(!Set.of("DENIED","FAILURE").contains(e.outcome())||e.targetId()!=null||!e.protectedMetadata().isEmpty())
            throw new IllegalArgumentException("Sanitized denial required");
        write(e);
    }
    private void write(IdentityPorts.Event e) {
        TransactionGuard.require(jdbc);
        if(e.action()==null||e.action().length()>255||e.targetType()==null||e.targetType().length()>50||
            !Set.of("USER","ROLE","TEAM","SELLER","SESSION","API","CUSTOMER","NOTICE","OPPORTUNITY","TASK","IMPORTCSV","LEAD","VISIT","AFTERSALES","CAMPAIGN","ROUTING_CALENDAR","CONVERSATION","ATTACHMENT","MESSAGE","EQUIPMENT","PROPOSAL").contains(e.targetType()) ||
            e.correlationId()==null||e.at()==null||!e.protectedMetadata().keySet().stream().allMatch("reason"::equals) ||
            e.protectedMetadata().values().stream().anyMatch(v->v.length()>500))
            throw new IllegalArgumentException("Invalid audit event");
        jdbc.update("insert into audit_events(id,actor_user_id,actor_type,action,target_type,target_id,outcome,reason_code,correlation_id,created_at,metadata) "+
            "values (?,?,?,?,?,?,?,?,?,?,?::jsonb)",UUID.randomUUID(),e.actorId(),e.actorId()==null?"ANONYMOUS":"HUMAN",
            e.action(),e.targetType(),e.targetId(),e.outcome(),e.reasonCode(),e.correlationId(),Timestamp.from(e.at()),
            json.writeValueAsString(e.protectedMetadata()));
    }
}

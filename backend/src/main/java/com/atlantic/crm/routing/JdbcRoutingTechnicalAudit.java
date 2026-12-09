package com.atlantic.crm.routing;

import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

/** Candidate append-only technical audit. Requires reviewed audit schema support for TECHNICAL.
 * No human UUID is synthesized; no bean or endpoint. */
public final class JdbcRoutingTechnicalAudit implements RoutingTechnicalTransaction.AuditSink {
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 public JdbcRoutingTechnicalAudit(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=Objects.requireNonNull(jdbc);this.json=Objects.requireNonNull(json);}
 @Override public void append(RoutingTechnicalAccess.TechnicalAudit e){
  Objects.requireNonNull(e);
  if(!TransactionSynchronizationManager.isActualTransactionActive()||
     !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))throw new IllegalStateException("ROUTING_TECHNICAL_TRANSACTION_REQUIRED");
  if(e.outcome()==RoutingLifecycle.Outcome.BLOCKED)throw new IllegalArgumentException("Blocked operation cannot be successful");
  String metadata=json.writeValueAsString(Map.of("actorCode",e.actorCode(),"grantVersion",Long.toString(e.version()),
   "teamId",e.teamId().toString(),"episodeId",e.episodeId().toString(),"routingOutcome",e.outcome().name()));
  if(jdbc.update("""
    insert into audit_events(id,actor_user_id,actor_type,action,target_type,target_id,outcome,reason_code,correlation_id,created_at,metadata)
    values (?,null,'TECHNICAL','ROUTING_WORKER_PROCESS','CONVERSATION',?,'SUCCESS',null,?,?,?::jsonb)
    """,UUID.randomUUID(),e.conversationId(),e.correlationId(),Timestamp.from(e.at()),metadata)!=1)throw new IllegalStateException("ROUTING_TECHNICAL_AUDIT_UNAVAILABLE");
 }
}


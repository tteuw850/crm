package com.atlantic.crm.routing;

import java.time.Clock;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.atlantic.crm.identity.IdentityException;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

/** Candidate technical boundary. No scheduler, bean, human principal or default effect.
 * Authority must lock/revalidate persisted grants on the same database transaction.
 * Effect must lock the exact conversation/episode before routing rows, revalidate due snapshot,
 * and perform domain transitions without external I/O. */
public final class RoutingTechnicalTransaction {
 public record Cursor(long grantVersion,Due due){}
 public record Batch(long grantVersion,List<Due> items,Cursor next){public Batch{items=List.copyOf(items);}}
 @FunctionalInterface public interface Effect {Result apply(Due due,RoutingTechnicalAccess.Grant grant);}
 @FunctionalInterface public interface AuditSink {void append(RoutingTechnicalAccess.TechnicalAudit event);}
 private final JdbcRoutingStore store;private final RoutingTechnicalAccess access;private final Effect effect;private final AuditSink audit;
 private final Clock clock;private final TransactionTemplate tx;
 public RoutingTechnicalTransaction(JdbcRoutingStore store,RoutingTechnicalAccess access,Effect effect,AuditSink audit,Clock clock,PlatformTransactionManager manager){
  this.store=Objects.requireNonNull(store);this.access=Objects.requireNonNull(access);this.effect=Objects.requireNonNull(effect);this.audit=Objects.requireNonNull(audit);this.clock=Objects.requireNonNull(clock);
  tx=new TransactionTemplate(Objects.requireNonNull(manager));tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
 }
 /** Builds the actual worker-only domain; no human authority supplied. */
 public static RoutingTechnicalTransaction forConversationDomain(org.springframework.jdbc.core.JdbcTemplate jdbc,
     RoutingTechnicalAccess access,com.atlantic.crm.conversation.AttendanceReadAccess.PersonalGrants personal,
     java.util.function.Function<UUID,BusinessCalendar> calendar,AuditSink audit,Clock clock,PlatformTransactionManager manager){
  var store=new JdbcRoutingStore(jdbc);
  var domain=com.atlantic.crm.conversation.ConversationRoutingDomain.technical(jdbc,access,personal,calendar);
  var coordinator=new RoutingCoordinator(store,domain,clock,manager);
  return new RoutingTechnicalTransaction(store,access,(due,grant)->coordinator.processDue(due),audit,clock,manager);
 }
 private static IdentityException forbidden(){return new IdentityException(403,"ROUTING_WORKER_FORBIDDEN");}
 public Batch scan(int limit,Cursor after){
  if(limit<1||limit>100)throw new IllegalArgumentException("INVALID_BATCH");
  return Objects.requireNonNull(tx.execute(s->{
   var grant=access.requireScan();
   if(after!=null&&(after.grantVersion()!=grant.version()||after.due()==null||!grant.teams().contains(after.due().key().teamId())))throw forbidden();
   var rows=store.due(clock.instant(),limit,after==null?null:after.due(),grant.teams());
   if(!grant.equals(access.requireScan()))throw forbidden();
   return new Batch(grant.version(),rows,rows.size()==limit?new Cursor(grant.version(),rows.getLast()):null);
  }));
 }
 public Result process(Due due,long grantVersion){
  Objects.requireNonNull(due);
  return Objects.requireNonNull(tx.execute(s->{
   var grant=access.requireProcess(due.key());
   if(grant.version()!=grantVersion)throw forbidden();
   Result result=Objects.requireNonNull(effect.apply(due,grant));
   if(result.outcome()==Outcome.BLOCKED||!grant.equals(access.requireProcess(due.key())))throw forbidden();
   if(result.outcome()!=Outcome.NOT_DUE&&result.outcome()!=Outcome.ALREADY_TERMINAL)
    audit.append(access.audit(due.key(),UUID.randomUUID(),clock.instant(),result.outcome()));
   if(!grant.equals(access.requireProcess(due.key())))throw forbidden();
   return result;
  }));
 }
}


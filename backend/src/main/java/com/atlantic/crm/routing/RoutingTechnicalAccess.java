package com.atlantic.crm.routing;
import java.time.*;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

/** Independent technical-identity boundary. Not a human session, scheduler or Spring bean. */
public final class RoutingTechnicalAccess {
 public static final String IDENTITY="routing-worker",SCAN="routing.due.read",PROCESS="routing.due.process";
 public static final Set<String> CAPABILITIES=Set.of(SCAN,PROCESS);
 public record Grant(String identity,long version,boolean active,Set<String> capabilities,Set<UUID> teams){
  public Grant{capabilities=Set.copyOf(capabilities);teams=Set.copyOf(teams);}
 }
 @FunctionalInterface public interface Authority {Optional<Grant> current();}
 /** Distinct actor type; persistence must implement this atomically with the actual transition. */
 public record TechnicalAudit(String actorType,String actorCode,long version,UUID teamId,UUID conversationId,UUID episodeId,UUID correlationId,Instant at,Outcome outcome){
  public TechnicalAudit{
   if(!"TECHNICAL".equals(actorType)||!IDENTITY.equals(actorCode)||version<0||teamId==null||conversationId==null||episodeId==null||correlationId==null||at==null||outcome==null)throw new IllegalArgumentException("Invalid technical audit");
  }
 }
 private final Authority authority;
 public RoutingTechnicalAccess(Authority authority){this.authority=Objects.requireNonNull(authority);}
 private Grant require(String capability){
  Grant g=Objects.requireNonNull(authority.current()).orElse(null);
  if(g==null||!IDENTITY.equals(g.identity())||g.version()<0||!g.active()||g.teams().isEmpty()||
    !CAPABILITIES.containsAll(g.capabilities())||!g.capabilities().contains(capability))throw new IdentityException(403,"ROUTING_WORKER_FORBIDDEN");
  return g;
 }
 public Grant requireScan(){return require(SCAN);}
 public Set<UUID> scanTeams(){return requireScan().teams();}
 /** Caller provides the existing shared transaction, never scans outside the current grant. */
 List<Due> scan(JdbcRoutingStore store,Instant now,int limit,Due after){
  if(limit<1||limit>100||now==null)throw new IllegalArgumentException("INVALID_BATCH");
  return store.due(now,limit,after,scanTeams());
 }
 public Grant requireProcessing(){return require(PROCESS);}
 public Grant requireProcess(Key key){
  Grant g=require(PROCESS);
  if(key==null||!g.teams().contains(key.teamId()))throw new IdentityException(403,"ROUTING_WORKER_FORBIDDEN");
  return g;
 }
 public TechnicalAudit audit(Key key,UUID correlation,Instant at,Outcome outcome){
  Grant g=requireProcess(key);
  return new TechnicalAudit("TECHNICAL",g.identity(),g.version(),key.teamId(),key.conversationId(),key.episodeId(),correlation,at,outcome);
 }
}


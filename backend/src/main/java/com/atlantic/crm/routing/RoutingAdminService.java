package com.atlantic.crm.routing;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.security.*;
import com.atlantic.crm.conversation.ConversationRoutingDomain;
import com.atlantic.crm.conversation.ConversationModel.*;
import java.time.*;
import java.util.*;
import java.security.MessageDigest;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

public final class RoutingAdminService {
 public record CalendarView(long version,List<LocalDate> holidays){}
 public record Change(long expectedVersion,List<LocalDate> holidays){}
 public record AlertPage(List<Alert> items){}
 private final JdbcTemplate j;private final CommercialAccess access;private final Sessions sessions;private final Audit audit;private final Idempotency receipts;private final Clock clock;private final PlatformTransactionManager manager;private final ObjectMapper json;private final TransactionTemplate tx,independent;
 public RoutingAdminService(JdbcTemplate j,CommercialAccess a,Sessions s,Audit audit,Idempotency receipts,Clock clock,PlatformTransactionManager manager,ObjectMapper json){this.j=j;access=a;sessions=s;this.audit=audit;this.receipts=receipts;this.clock=clock;this.manager=manager;this.json=json;tx=new TransactionTemplate(manager);independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);}
 private CalendarView read(boolean lock){var rows=j.query("select version,holidays from routing_calendar_settings where singleton=true"+(lock?" for update":""),(r,n)->new CalendarView(r.getLong(1),r.getString(2).isEmpty()?List.of():Arrays.stream(r.getString(2).split(",")).map(LocalDate::parse).toList()));if(rows.size()!=1)throw unavailable();return rows.getFirst();}
 private static IdentityException unavailable(){return new IdentityException(503,"ROUTING_DEPENDENCY_UNAVAILABLE");}
 private static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
 private static void master(CommercialAccess.Actor a){if(a.require("routing.calendar.manage")!=CommercialPermissions.Scope.GLOBAL||!"MASTER".equals(a.role()))throw new IdentityException(403,"FORBIDDEN");}
 private static Change normalize(Change c){if(c==null||c.expectedVersion()<0||c.holidays()==null||c.holidays().size()>500||c.holidays().stream().anyMatch(d->d==null||d.getYear()<2000||d.getYear()>2099)||new HashSet<>(c.holidays()).size()!=c.holidays().size())throw bad();return new Change(c.expectedVersion(),c.holidays().stream().sorted().toList());}
 private String hash(Change c){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(c)));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
 public CalendarView calendar(){try{return tx.execute(st->{master(access.resolve());return read(false);});}catch(IdentityException e){throw e;}catch(RuntimeException e){throw unavailable();}}
 public AlertPage alerts(int limit){if(limit<1||limit>100)throw bad();try{return tx.execute(st->{var a=access.resolve();var scope=a.require("alert.read");if(scope!=CommercialPermissions.Scope.GLOBAL&&scope!=CommercialPermissions.Scope.TEAM)throw new IdentityException(403,"FORBIDDEN");return new AlertPage(new JdbcRoutingStore(j).alerts(new AlertAccess(true,scope==CommercialPermissions.Scope.GLOBAL,a.teams()),limit));});}catch(IdentityException e){throw e;}catch(RuntimeException e){throw unavailable();}}
 public Receipt change(Change raw,String key){
  UUID correlation=UUID.randomUUID();var actor=new java.util.concurrent.atomic.AtomicReference<UUID>();
  try{return tx.execute(st->{var a=access.resolve();actor.set(a.id());master(a);Change c=normalize(raw);if(key==null||!key.matches("[!-~]{1,128}"))throw bad();var old=read(true);
   return receipts.execute(new com.atlantic.crm.identity.IdentityPorts.Key(a.id(),"PUT","/api/v1/routing/calendar",key),hash(c),clock.instant(),()->{
    if(old.version()!=c.expectedVersion())throw new IdentityException(409,"VERSION_CONFLICT");
    var keys=j.query("select conversation_id,episode_id,team_id from routing_cycles where state in ('WAITING','OFFERED') order by conversation_id,episode_id limit 1001",(r,n)->new RoutingLifecycle.Key(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class)));
    if(keys.size()>1000)throw new IdentityException(409,"CALENDAR_ACTIVE_CYCLE_LIMIT");
    Instant effective=clock.instant();var revised=new BusinessCalendar(Set.copyOf(c.holidays()));
    var authority=new ConversationRoutingDomain.Authority(){
      public Optional<ConversationRoutingDomain.Grant> operation(RoutingLifecycle.Key k,Operation op,Conversation conversation,ChannelRef channel){
       if(op!=Operation.CALENDAR_CHANGE||!"FAKE".equals(channel.mode()))return Optional.empty();var current=access.resolve();master(current);var p=sessions.current();return p!=null&&p.userId().equals(a.id())&&p.authzVersion()==a.version()?Optional.of(new ConversationRoutingDomain.Grant(p,"routing.calendar.manage")):Optional.empty();
      }
      public Optional<ConversationRoutingDomain.Grant> worker(){return Optional.empty();}
      public Optional<ConversationRoutingDomain.AlertGrant> alerts(){return Optional.empty();}
      public boolean sellerAllowed(ConversationRoutingDomain.Grant g,Operation op,Conversation conversation,ChannelRef channel,UUID seller){return false;}
      public BusinessCalendar calendar(ConversationRoutingDomain.Grant g,UUID team){return revised;}
    };
    var coordinator=new RoutingCoordinator(new JdbcRoutingStore(j),new ConversationRoutingDomain(j,authority,audit),Clock.fixed(effective,BusinessCalendar.ZONE),manager);
    for(var k:keys){
      var result=coordinator.recalculateCalendar(k);if(result.outcome()==Outcome.BLOCKED)throw new IdentityException(409,"CALENDAR_RECALCULATION_BLOCKED");
      // WAITING cycles have no active budget. Reopen eligibility at the next business instant.
      j.update("update routing_cycles set next_check_at=? where conversation_id=? and episode_id=? and team_id=? and state='WAITING'",Timestamp.from(revised.nextOpen(effective)),k.conversationId(),k.episodeId(),k.teamId());
    }
    if(j.update("update routing_calendar_settings set version=version+1,holidays=? where singleton=true and version=?",String.join(",",c.holidays().stream().map(Object::toString).toList()),old.version())!=1)throw new IdentityException(409,"VERSION_CONFLICT");
    audit.success(new Event(a.id(),"ROUTING_CALENDAR_UPDATE","ROUTING_CALENDAR",null,"SUCCESS",null,correlation,effective,Map.of()));
    return new Receipt(200,json.writeValueAsString(new CalendarView(old.version()+1,c.holidays())));
   });});}catch(RuntimeException ex){var safe=ex instanceof IdentityException e?e:unavailable();try{independent.executeWithoutResult(st->audit.deniedOrFailed(new Event(actor.get(),"ROUTING_CALENDAR_UPDATE","ROUTING_CALENDAR",null,safe.status()<500?"DENIED":"FAILURE",safe.code(),correlation,clock.instant(),Map.of())));}catch(RuntimeException e){throw unavailable();}throw safe;}
 }
}


package com.atlantic.crm.lead;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.security.CommercialAccess;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.lead.LeadModel.*;
import static com.atlantic.crm.lead.LeadErrors.*;

/** A113 scope and validation, with explicitly approved classification and assignment extensions.
 * No automatic state transitions, no automatic routing, no grants. */
public final class ManagedLeadService {
 public record History(UUID id,long version,String action,UUID beforeAssignee,UUID afterAssignee,UUID beforeTeam,UUID afterTeam,String beforeClassification,String afterClassification,UUID actorId,Instant occurredAt){}
 public record Destination(UUID id,String name,UUID teamId){}
 private final JdbcTemplate j;private final JdbcLeadRepository repo;private final CommercialAccess access;private final Idempotency receipts;private final Audit audit;private final IdentityCursor cursor;private final ObjectMapper json;private final Clock clock;private final TransactionTemplate tx,independent;
 public ManagedLeadService(JdbcTemplate j,CommercialAccess access,Idempotency receipts,Audit audit,IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager tm){
  this.j=j;repo=new JdbcLeadRepository(j);this.access=access;this.receipts=receipts;this.audit=audit;this.cursor=cursor;this.json=json;this.clock=clock;
  tx=new TransactionTemplate(tm);tx.setPropagationBehavior(3);independent=new TransactionTemplate(tm);independent.setPropagationBehavior(3);
 }
 private final class Attempt{final String action;final UUID correlation=UUID.randomUUID();UUID actor;Attempt(String a){action=a;}Event event(String outcome,UUID target,String reason){return new Event(actor,action,"LEAD",target,outcome,reason,correlation,clock.instant(),Map.of());}}
 private <T>T run(String action,Function<Attempt,T> f){Attempt at=new Attempt(action);try{return tx.execute(s->f.apply(at));}catch(RuntimeException e){
  IdentityException safe=e instanceof IdentityException ie?ie:unavailable();try{independent.executeWithoutResult(s->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}catch(RuntimeException ex){throw unavailable();}throw safe;}}
 private CommercialAccess.Actor actor(Attempt a){var x=access.resolve();a.actor=x.id();return x;}
 private JdbcLeadRepository.Access scope(CommercialAccess.Actor a){return new JdbcLeadRepository.Access(a.id(),a.version(),a.role(),Scope.valueOf(a.role().equals("MASTER")?"GLOBAL":a.role().equals("SUPERVISOR")?"TEAM":"OWN"),a.teams().size()==1?a.teams().iterator().next():null,a.capabilities());}
 private String hash(Object o){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(o)));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
 private String binding(CommercialAccess.Actor a,Object f){return "managed-lead|"+a.id()+"|"+a.version()+"|"+a.role()+"|"+a.teams()+"|"+hash(f);}
 private boolean global(CommercialAccess.Actor a){return "MASTER".equals(a.role());}
 private void queueAccess(CommercialAccess.Actor a){a.require("lead.queue.read");if(!global(a)&&a.teams().size()!=1)throw forbidden();if(a.role().startsWith("SELLER_")&&!repo.eligible(a.id(),a.teams().iterator().next()))throw forbidden();}
 private View view(CommercialAccess.Actor a,UUID id){if(!a.has("lead.read"))throw missing();return repo.visible(scope(a),id,true);}
 private View redact(CommercialAccess.Actor a,View v){if(v.customerId()==null||(a.has("customer.read")&&repo.customerVisible(scope(a),v,v.customerId(),false)))return v;
  return new View(v.id(),v.name(),v.phone(),v.email(),v.interest(),v.origin(),v.state(),v.classification(),v.assigneeId(),v.teamId(),null,v.version(),v.createdAt(),v.updatedAt());}
 private View queueItem(CommercialAccess.Actor a,UUID id){
  if(global(a)){var rows=j.query("select * from leads where id=? for update",JdbcLeadRepository::row,id);if(rows.size()!=1)throw missing();return rows.getFirst();}
  return repo.queueAction(scope(a),id);
 }
 private void checkCode(String c){if(c!=null&&!Set.of("COLD","WARM","HOT").contains(c))throw bad();}
 public Page<View> list(Filter input){return run("LEAD_LIST",at->{var a=actor(at);a.require("lead.read");var f=LeadInput.filter(input);checkCode(f.classification());String b=binding(a,new Filter(f.q(),f.state(),f.classification(),f.limit(),null));var rows=repo.list(scope(a),f,cursor.decode(b,f.cursor()));var items=rows.stream().limit(f.limit()).map(v->redact(a,v)).toList();return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);});}
 public View get(UUID id){return run("LEAD_READ",at->{var a=actor(at);return redact(a,view(a,id));});}
 public Page<QueueItem> queue(QueueFilter f){return run("LEAD_QUEUE",at->{var a=actor(at);queueAccess(a);LeadInput.page(f.limit(),f.cursor());String b=binding(a,List.of("queue",f.limit()));UUID after=cursor.decode(b,f.cursor());
  List<QueueItem> rows=global(a)?j.query("select l.id,l.team_id,l.version,l.created_at from leads l join teams t on t.id=l.team_id and t.active where l.assignee_id is null and l.state='WAITING' and (?::uuid is null or l.id>?) order by l.id limit ?",(r,n)->new QueueItem(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getLong(3),r.getTimestamp(4).toInstant()),after,after,f.limit()+1):repo.queue(scope(a),f,after);
  var items=rows.stream().limit(f.limit()).toList();return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);});}
 private UUID destination(CommercialAccess.Actor a,UUID dest){if(dest==null)throw bad();var teams=j.queryForList("select t.id from teams t join team_members m on m.team_id=t.id and m.left_at is null where m.user_id=? and t.active",UUID.class,dest);
  if(teams.size()!=1||!repo.eligible(dest,teams.getFirst())||(!global(a)&&!a.teams().equals(Set.of(teams.getFirst()))))throw missing();return teams.getFirst();}
 private void compatible(View before,UUID dest,UUID team){
  if(before.customerId()!=null&&!Boolean.TRUE.equals(j.queryForObject("select exists(select 1 from customers where id=? and active and owner_user_id=? and team_id=?)",Boolean.class,before.customerId(),dest,team)))throw conflict("LINK_SCOPE_CONFLICT");
  if(Boolean.TRUE.equals(j.queryForObject("select exists(select 1 from opportunities where lead_id=? and (assignee_id<>? or team_id<>?))",Boolean.class,before.id(),dest,team)))throw conflict("LINK_SCOPE_CONFLICT");
  // Keep the CSV ledger intact; a transfer may not introduce a duplicate phone in destination portfolio.
  if(Boolean.TRUE.equals(j.queryForObject("select exists(select 1 from leads where id<>? and assignee_id=? and team_id=? and phone=?)",Boolean.class,before.id(),dest,team,before.phone())))throw conflict("PORTFOLIO_DUPLICATE");
 }
 private void history(View v,long version,String action,UUID dest,UUID team,String classification,UUID actor){
  j.update("insert into lead_change_history(id,lead_id,version,action,before_assignee,after_assignee,before_team,after_team,before_classification,after_classification,actor_id,occurred_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),v.id(),version,action,v.assigneeId(),dest,v.teamId(),team,v.classification(),classification,actor,java.sql.Timestamp.from(clock.instant()));}
 private Receipt execute(CommercialAccess.Actor a,UUID id,String action,String key,Object body,java.util.function.Supplier<Receipt> effect){return receipts.execute(new Key(a.id(),"PUT","/api/v1/leads/"+id+"/"+action,LeadInput.key(key)),hash(body),clock.instant(),effect);}
 private Receipt receipt(UUID id,long v){return new Receipt(200,json.writeValueAsString(new Mutation(id,v)));}
 private void editable(View v,long expected){if(expected<0)throw bad();if(v.version()!=expected)throw conflict("VERSION_CONFLICT");if(v.state()==State.FINISHED)throw conflict("STATE_CONFLICT");}
 public Receipt classify(UUID id,Classify in,String key){return run("LEAD_CLASSIFY",at->{var a=actor(at);View v=view(a,id);a.require("lead.classify");if(in==null)throw bad();checkCode(in.classification());return execute(a,id,"classification",key,in,()->{editable(v,in.expectedVersion());repo.classify(v,in.classification(),clock.instant());history(v,v.version()+1,"CLASSIFY",v.assigneeId(),v.teamId(),in.classification(),a.id());audit.success(at.event("SUCCESS",id,null));return receipt(id,v.version()+1);});});}
 public Receipt assign(UUID id,Assign in,String key){if(in==null)throw bad();return change(id,in.assigneeId(),in.expectedVersion(),"assignee",in,key);}
 public Receipt claim(UUID id,Claim in,String key){if(in==null)throw bad();return change(id,null,in.expectedVersion(),"claim",in,key);}
 public Receipt transfer(UUID id,Assign in,String key){if(in==null)throw bad();return change(id,in.assigneeId(),in.expectedVersion(),"transfer",in,key);}
 private Receipt change(UUID id,UUID dest,long expected,String action,Object body,String key){return run("LEAD_"+action.toUpperCase(Locale.ROOT),at->{
  var a=actor(at);boolean transfer=action.equals("transfer"),claim=action.equals("claim");a.require("lead.read");a.require("lead."+ (transfer?"transfer":claim?"claim":"assign"));if(!transfer)queueAccess(a);
  if(claim!=a.role().startsWith("SELLER_"))throw forbidden();if(!claim&&dest==null)throw bad();
  View before=transfer?view(a,id):queueItem(a,id);UUID target=claim?a.id():dest;UUID team=destination(a,target);
  if(claim&&!before.teamId().equals(team))throw missing();if(!transfer&&before.assigneeId()!=null&&!before.assigneeId().equals(target))throw conflict("STATE_CONFLICT");
  return execute(a,id,action,key,body,()->{editable(before,expected);
   if(transfer?(before.assigneeId()==null||before.assigneeId().equals(target)):(before.assigneeId()!=null||before.state()!=State.WAITING))throw conflict("STATE_CONFLICT");
   compatible(before,target,team);
   if(j.update("update leads set assignee_id=?,team_id=?,version=version+1,updated_at=? where id=? and version=?",target,team,java.sql.Timestamp.from(clock.instant()),id,before.version())!=1)throw conflict("VERSION_CONFLICT");
   history(before,before.version()+1,transfer?"TRANSFER":claim?"CLAIM":"ASSIGN",target,team,before.classification(),a.id());audit.success(at.event("SUCCESS",id,null));return receipt(id,before.version()+1);});});}
 public Page<History> history(UUID id,int limit,String token){return run("LEAD_HISTORY",at->{var a=actor(at);view(a,id);a.require("lead.history.read");LeadInput.page(limit,token);String b=binding(a,List.of("history",id,limit));UUID after=cursor.decode(b,token);
  var rows=j.query("select * from lead_change_history where lead_id=? and (?::uuid is null or id>?) order by id limit ?",(r,n)->new History(r.getObject("id",UUID.class),r.getLong("version"),r.getString("action"),r.getObject("before_assignee",UUID.class),r.getObject("after_assignee",UUID.class),r.getObject("before_team",UUID.class),r.getObject("after_team",UUID.class),r.getString("before_classification"),r.getString("after_classification"),r.getObject("actor_id",UUID.class),r.getTimestamp("occurred_at").toInstant()),id,after,after,limit+1);
  var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);});}
 public Page<Destination> destinations(int limit,String token){return run("LEAD_DESTINATIONS",at->{var a=actor(at);if(!a.has("lead.assign")&&!a.has("lead.transfer"))throw forbidden();LeadInput.page(limit,token);String b=binding(a,List.of("destinations",limit));UUID after=cursor.decode(b,token);
  var rows=j.query("select u.id,u.name,t.id as team_id from users u join seller_profiles s on s.user_id=u.id and s.active join team_members m on m.user_id=u.id and m.left_at is null join teams t on t.id=m.team_id and t.active join user_roles ur on ur.user_id=u.id and ur.revoked_at is null join roles r on r.id=ur.role_id and r.active where u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and s.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and s.type='EXTERNAL')) and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1 and (select count(*) from team_members x join teams y on y.id=x.team_id and y.active where x.user_id=u.id and x.left_at is null)=1 and (?::uuid is null or t.id=?) and (?::uuid is null or u.id>?) order by u.id limit ?",(r,n)->new Destination(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class)),global(a)?null:a.teams().iterator().next(),global(a)?null:a.teams().iterator().next(),after,after,limit+1);
  var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);});}
}

package com.atlantic.crm.equipment;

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
import static com.atlantic.crm.equipment.EquipmentModel.*;
import static com.atlantic.crm.equipment.EquipmentErrors.*;

/** Laboratory extension of A112; current customer scope and all writes share one transaction. */
public final class ManagedEquipmentService {
 public record Item(UUID id,UUID customerId,String model,String serial,Instant createdAt,long version){}
 public record Result(UUID id,long version){}
 public record Edit(long expectedVersion,String model,String serial){}
 public record History(UUID id,long version,String action,String beforeModel,String beforeSerial,String afterModel,String afterSerial,UUID actorId,Instant occurredAt){}
 private final JdbcTemplate j;private final JdbcEquipmentRepository repo;private final CommercialAccess access;
 private final Idempotency receipts;private final Audit audit;private final IdentityCursor cursor;private final ObjectMapper json;private final Clock clock;
 private final TransactionTemplate tx,independent;
 public ManagedEquipmentService(JdbcTemplate j,CommercialAccess access,Idempotency receipts,Audit audit,IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager tm){
  this.j=j;this.repo=new JdbcEquipmentRepository(j);this.access=access;this.receipts=receipts;this.audit=audit;this.cursor=cursor;this.json=json;this.clock=clock;
  tx=new TransactionTemplate(tm);tx.setPropagationBehavior(3);independent=new TransactionTemplate(tm);independent.setPropagationBehavior(3);
 }
 private final class Attempt{
  final String action;final UUID correlation=UUID.randomUUID();UUID actor;
  Attempt(String a){action=a;}
  Event event(String outcome,UUID target,String reason){return new Event(actor,action,"EQUIPMENT",target,outcome,reason,correlation,clock.instant(),Map.of());}
 }
 private <T>T run(String action,Function<Attempt,T> f){Attempt at=new Attempt(action);try{return tx.execute(s->f.apply(at));}catch(RuntimeException e){
  IdentityException safe=e instanceof IdentityException ie?ie:unavailable();
  try{independent.executeWithoutResult(s->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}catch(RuntimeException ex){throw unavailable();}throw safe;}}
 private CommercialAccess.Actor actor(Attempt a){var x=access.resolve();a.actor=x.id();return x;}
 private JdbcEquipmentRepository.Access scope(CommercialAccess.Actor a){return new JdbcEquipmentRepository.Access(a.id(),a.version(),a.role(),com.atlantic.crm.customer.CustomerPolicy.Scope.valueOf(a.role().equals("MASTER")?"GLOBAL":a.role().equals("SUPERVISOR")?"TEAM":"OWN"),a.teams().size()==1?a.teams().iterator().next():null,a.capabilities());}
 private void customer(CommercialAccess.Actor a,UUID customer,String cap){
  if(customer==null)throw bad();if(!access.customerVisible(a,customer,"customer.read"))throw missing();
  if(!access.customerVisible(a,customer,cap))throw forbidden();
 }
 private Item item(JdbcEquipmentRepository.Access a,UUID customer,UUID id){View v=repo.get(a,id,true);if(!customer.equals(v.customerId()))throw missing();
  Long version=j.queryForObject("select version from equipment where id=?",Long.class,id);return new Item(v.id(),v.customerId(),v.model(),v.serial(),v.createdAt(),version);}
 private String hash(Object o){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(o)));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
 private Receipt receipt(UUID id,long version,int status){return new Receipt(status,json.writeValueAsString(new Result(id,version)));}
 private void history(Item before,Item after,UUID actor,String action){j.update("insert into equipment_history(id,equipment_id,version,action,before_model,before_serial,after_model,after_serial,actor_id,occurred_at) values(?,?,?,?,?,?,?,?,?,?)",
  UUID.randomUUID(),after.id(),after.version(),action,before==null?null:before.model(),before==null?null:before.serial(),after.model(),after.serial(),actor,java.sql.Timestamp.from(clock.instant()));}
 public com.atlantic.crm.identity.IdentityDtos.Page<Item> list(Filter input){return run("EQUIPMENT_SEARCH",at->{
  var a=actor(at);var f=EquipmentInput.filter(input);customer(a,f.customerId(),"customer.read");var sc=scope(a);
  String b="managed-equipment|"+a.id()+"|"+a.version()+"|"+a.role()+"|"+a.teams()+"|"+hash(new Filter(f.customerId(),f.model(),f.serial(),f.limit(),null));
  var rows=repo.search(sc,f,cursor.decode(b,f.cursor()));var items=rows.stream().limit(f.limit()).map(v->item(sc,f.customerId(),v.id())).toList();
  return new com.atlantic.crm.identity.IdentityDtos.Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);});}
 public Receipt register(UUID customer,Register input,String key){return run("EQUIPMENT_REGISTER",at->{
  var a=actor(at);var data=EquipmentInput.register(input);if(!customer.equals(data.customerId()))throw bad();customer(a,customer,"equipment.create");var sc=scope(a);
  var r=receipts.execute(new Key(a.id(),"POST","/api/v1/customers/"+customer+"/equipment",EquipmentInput.key(key)),hash(data),clock.instant(),()->{
   UUID id=repo.insert(data,clock.instant());Item after=item(sc,customer,id);history(null,after,a.id(),"REGISTER");audit.success(at.event("SUCCESS",id,null));return receipt(id,0,201);});
  item(sc,customer,UUID.fromString(json.readTree(r.json()).get("id").asText()));return r;});}
 public Receipt edit(UUID customer,UUID id,Edit input,String key){return run("EQUIPMENT_EDIT",at->{
  var a=actor(at);customer(a,customer,"equipment.update");var sc=scope(a);Item before=item(sc,customer,id);
  if(input==null||input.expectedVersion()<0)throw bad();var data=EquipmentInput.register(new Register(customer,input.model(),input.serial()));var n=new Edit(input.expectedVersion(),data.model(),data.serial());
  return receipts.execute(new Key(a.id(),"PUT","/api/v1/customers/"+customer+"/equipment/"+id,EquipmentInput.key(key)),hash(n),clock.instant(),()->{
   if(before.version()!=n.expectedVersion())throw conflict("VERSION_CONFLICT");
   if(j.update("update equipment set model=?,serial=?,version=version+1 where id=? and customer_id=? and version=?",n.model(),n.serial(),id,customer,before.version())!=1)throw conflict("VERSION_CONFLICT");
   Item after=item(sc,customer,id);history(before,after,a.id(),"EDIT");audit.success(at.event("SUCCESS",id,null));return receipt(id,after.version(),200);});});}
 public com.atlantic.crm.identity.IdentityDtos.Page<History> history(UUID customer,UUID id,int limit,String token){return run("EQUIPMENT_HISTORY",at->{
  var a=actor(at);customer(a,customer,"equipment.history.read");item(scope(a),customer,id);if(limit<1||limit>100)throw bad();
  String binding="equipment-history|"+a.id()+"|"+a.version()+"|"+a.role()+"|"+a.teams()+"|"+customer+"|"+id+"|"+limit;
  UUID after=cursor.decode(binding,token);var rows=j.query("select * from equipment_history where equipment_id=? and (?::uuid is null or id>?) order by id limit ?",(rs,n)->new History(rs.getObject("id",UUID.class),rs.getLong("version"),rs.getString("action"),rs.getString("before_model"),rs.getString("before_serial"),rs.getString("after_model"),rs.getString("after_serial"),rs.getObject("actor_id",UUID.class),rs.getTimestamp("occurred_at").toInstant()),id,after,after,limit+1);
  var items=rows.stream().limit(limit).toList();return new com.atlantic.crm.identity.IdentityDtos.Page<>(items,rows.size()>limit?cursor.encode(binding,items.getLast().id()):null);});}
}

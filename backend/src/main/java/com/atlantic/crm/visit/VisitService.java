package com.atlantic.crm.visit;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.security.*;
import java.sql.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.visit.VisitModel.*;

public final class VisitService {
    private final JdbcTemplate j;private final CommercialAccess access;private final Idempotency receipts;private final Audit audit;
    private final IdentityCursor cursor;private final ObjectMapper json;private final Clock clock;private final TransactionTemplate tx,independent;
    public VisitService(JdbcTemplate j,CommercialAccess access,Idempotency receipts,Audit audit,IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.j=j;this.access=access;this.receipts=receipts;this.audit=audit;this.cursor=cursor;this.json=json;this.clock=clock;
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private Instant now(){return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);}
    private final class Attempt{
        final String action;final UUID correlation=UUID.randomUUID();UUID actor;
        Attempt(String a){action=a;}
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"VISIT",target,outcome,code,correlation,now(),Map.of());}
        void success(UUID target){audit.success(event("SUCCESS",target,null));}
    }
    private <T>T run(String action,BiFunction<CommercialAccess.Actor,Attempt,T> f){
        Attempt at=new Attempt(action);
        try{return tx.execute(st->{var a=access.resolve();at.actor=a.id();return f.apply(a,at);});}
        catch(RuntimeException ex){
            IdentityException safe=ex instanceof IdentityException e?e:unavailable();
            for(Throwable t=ex;t!=null;t=t.getCause())if(t instanceof SQLException s&&Set.of("23P01","23505","40001","40P01").contains(s.getSQLState()))safe=conflict("VISIT_CONFLICT");
            final IdentityException failure=safe;
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(failure.status()<500?"DENIED":"FAILURE",null,failure.code())));}catch(RuntimeException ignored){throw unavailable();}
            throw failure;
        }
    }
    IdentityException rejectInput(IdentityException e){try{return run("VISIT_INVALID_INPUT",(a,at)->{throw e;});}catch(IdentityException safe){return safe;}}
    private String hash(Object x){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(x)));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
    private Receipt receipt(int status,UUID id,long version){return new Receipt(status,json.writeValueAsString(new Mutation(id,version)));}
    private Receipt execute(CommercialAccess.Actor a,String method,String route,String key,Object body,Supplier<Receipt> effect){
        if(key==null||!key.matches("[!-~]{1,128}"))throw bad();
        return receipts.execute(new Key(a.id(),method,route,key),hash(body),now(),effect);
    }
    private static View row(ResultSet r,int n)throws SQLException{
        return new View(r.getObject("id",UUID.class),r.getObject("customer_id",UUID.class),r.getString("customer_name"),r.getObject("assignee_id",UUID.class),r.getObject("team_id",UUID.class),r.getTimestamp("starts_at").toInstant(),r.getInt("duration_minutes"),r.getString("notes"),State.valueOf(r.getString("state")),r.getLong("version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    }
    private static final String BASE="select v.*,c.name as customer_name from commercial_visits v join customers c on c.id=v.customer_id and c.active and c.team_id=v.team_id and c.owner_user_id=v.assignee_id where true";
    private String scope(CommercialAccess.Actor a,String cap,List<Object> args){
        var scope=a.require(cap);var customer=a.require("customer.read");
        if(scope==CommercialPermissions.Scope.AUDIENCE||customer==CommercialPermissions.Scope.AUDIENCE)throw deny();
        if(scope==CommercialPermissions.Scope.OWN||customer==CommercialPermissions.Scope.OWN){args.add(a.teams().iterator().next());args.add(a.id());return " and v.team_id=? and v.assignee_id=?";}
        if(scope==CommercialPermissions.Scope.TEAM||customer==CommercialPermissions.Scope.TEAM){args.add(a.teams().iterator().next());return " and v.team_id=?";}
        return "";
    }
    private View visible(CommercialAccess.Actor a,UUID id,boolean lock){
        if(id==null)throw bad();if(!a.has("visit.read")||!a.has("customer.read"))throw missing();
        List<Object> args=new ArrayList<>();String sql=BASE+scope(a,"visit.read",args)+" and v.id=?";args.add(id);
        var rows=j.query(sql+(lock?" for update of v,c":""),VisitService::row,args.toArray());if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    private void check(CommercialAccess.Actor a,String cap,UUID owner,UUID team){a.require(cap);if(!a.visible(cap,owner,team))throw missing();}
    private UUID destination(CommercialAccess.Actor a,Draft d,String cap){
        a.require(cap);a.require("customer.read");
        var teams=j.queryForList("""
            select t.id from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active join seller_profiles sp on sp.user_id=u.id and sp.active
            join team_members m on m.user_id=u.id and m.left_at is null join teams t on t.id=m.team_id and t.active
            where u.id=? and u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL'))
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1 for update of u
            """,UUID.class,d.assigneeId());
        if(teams.size()!=1)throw missing();UUID team=teams.getFirst();
        check(a,cap,d.assigneeId(),team);check(a,"visit.read",d.assigneeId(),team);check(a,"customer.read",d.assigneeId(),team);
        if(!a.id().equals(d.assigneeId()))check(a,"visit.assign",d.assigneeId(),team);
        if(j.queryForList("select id from customers where id=? and owner_user_id=? and team_id=? and active for update",UUID.class,d.customerId(),d.assigneeId(),team).size()!=1)throw missing();
        return team;
    }
    private void overlap(Draft d,UUID except){
        List<Object> args=new ArrayList<>(List.of(d.assigneeId(),Timestamp.from(d.startsAt().plusSeconds(d.durationMinutes()*60L)),Timestamp.from(d.startsAt())));
        String sql="select id from commercial_visits where assignee_id=? and state='SCHEDULED' and starts_at<? and ends_at>?";
        if(except!=null){sql+=" and id<>?";args.add(except);}
        if(!j.queryForList(sql,UUID.class,args.toArray()).isEmpty())throw conflict("VISIT_SCHEDULE_CONFLICT");
    }
    private void history(UUID id,long version,String action,View old,Draft d,State next,UUID actor){
        j.update("insert into commercial_visit_history(id,visit_id,version,action,old_start,new_start,old_duration,new_duration,old_state,new_state,actor_id,occurred_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID(),id,version,action,old==null?null:Timestamp.from(old.startsAt()),Timestamp.from(d.startsAt()),old==null?null:old.durationMinutes(),d.durationMinutes(),old==null?null:old.state().name(),next.name(),actor,Timestamp.from(now()));
    }
    private String binding(CommercialAccess.Actor a,Object f){return "visit|"+a.id()+"|"+a.version()+"|"+a.role()+"|"+a.teams().stream().sorted().toList()+"|"+hash(f);}
    public Page<View> list(Filter raw){return run("VISIT_LIST",(a,at)->{
        Filter f=validate(raw);var args=new ArrayList<Object>();String sql=BASE+scope(a,"visit.read",args);
        if(f.from()!=null){sql+=" and v.starts_at<? and v.ends_at>?";args.add(Timestamp.from(f.until()));args.add(Timestamp.from(f.from()));}
        if(f.state()!=null){sql+=" and v.state=?";args.add(f.state().name());}
        String b=binding(a,new Filter(f.from(),f.until(),f.state(),f.limit(),null));UUID after=cursor.decode(b,f.cursor());
        if(after!=null){sql+=" and v.id>?";args.add(after);}args.add(f.limit()+1);
        var rows=j.query(sql+" order by v.id limit ?",VisitService::row,args.toArray());var items=rows.stream().limit(f.limit()).toList();
        return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);
    });}
    public View get(UUID id){return run("VISIT_READ",(a,at)->visible(a,id,false));}
    public Receipt create(Draft raw,String key){return run("VISIT_CREATE",(a,at)->{
        Draft d=validate(raw);UUID team=destination(a,d,"visit.create");
        Receipt r=execute(a,"POST","/api/v1/visits",key,d,()->{
            overlap(d,null);UUID id=UUID.randomUUID();Instant now=now();
            j.update("insert into commercial_visits(id,customer_id,assignee_id,team_id,starts_at,ends_at,duration_minutes,notes,state,version,created_at,updated_at) values(?,?,?,?,?,?,?,?,'SCHEDULED',0,?,?)",
                id,d.customerId(),d.assigneeId(),team,Timestamp.from(d.startsAt()),Timestamp.from(d.startsAt().plusSeconds(d.durationMinutes()*60L)),d.durationMinutes(),d.notes(),Timestamp.from(now),Timestamp.from(now));
            history(id,0,"CREATED",null,d,State.SCHEDULED,a.id());at.success(id);return receipt(201,id,0);
        });
        visible(a,UUID.fromString(json.readTree(r.json()).get("id").asText()),true);return r;
    });}
    private static void editable(View old,long expected){version(expected);if(old.version()!=expected)throw conflict("VERSION_CONFLICT");if(old.state()!=State.SCHEDULED)throw conflict("VISIT_TERMINAL");}
    public Receipt update(UUID id,Update input,String key){return run("VISIT_UPDATE",(a,at)->{
        View old=visible(a,id,true);check(a,"visit.update",old.assigneeId(),old.teamId());
        if(input==null)throw bad();version(input.expectedVersion());Draft d=validate(input.draft());UUID team=destination(a,d,"visit.update");
        if(!team.equals(old.teamId()))throw missing();
        return execute(a,"PUT","/api/v1/visits/"+id,key,new Update(input.expectedVersion(),d),()->{
            editable(old,input.expectedVersion());overlap(d,id);
            if(j.update("update commercial_visits set customer_id=?,assignee_id=?,starts_at=?,ends_at=?,duration_minutes=?,notes=?,version=version+1,updated_at=? where id=? and version=?",
                d.customerId(),d.assigneeId(),Timestamp.from(d.startsAt()),Timestamp.from(d.startsAt().plusSeconds(d.durationMinutes()*60L)),d.durationMinutes(),d.notes(),Timestamp.from(now()),id,old.version())!=1)throw conflict("VERSION_CONFLICT");
            history(id,old.version()+1,old.startsAt().equals(d.startsAt())&&old.durationMinutes()==d.durationMinutes()?"UPDATED":"RESCHEDULED",old,d,old.state(),a.id());at.success(id);return receipt(200,id,old.version()+1);
        });
    });}
    public Receipt change(UUID id,Change input,String key){return run("VISIT_STATE",(a,at)->{
        View old=visible(a,id,true);if(input==null||input.state()==null||input.state()==State.SCHEDULED)throw bad();version(input.expectedVersion());
        check(a,input.state()==State.CANCELLED?"visit.cancel":"visit.update",old.assigneeId(),old.teamId());
        return execute(a,"PUT","/api/v1/visits/"+id+"/state",key,input,()->{
            editable(old,input.expectedVersion());transition(old.state(),input.state());
            if(j.update("update commercial_visits set state=?,version=version+1,updated_at=? where id=? and version=?",input.state().name(),Timestamp.from(now()),id,old.version())!=1)throw conflict("VERSION_CONFLICT");
            history(id,old.version()+1,input.state().name(),old,new Draft(old.customerId(),old.assigneeId(),old.startsAt(),old.durationMinutes(),old.notes()),input.state(),a.id());at.success(id);return receipt(200,id,old.version()+1);
        });
    });}
    public Page<History> history(UUID id,int limit,String token){return run("VISIT_HISTORY",(a,at)->{
        visible(a,id,false);if(limit<1||limit>100)throw bad();String b=binding(a,List.of("history",id,limit));UUID after=cursor.decode(b,token);long boundary=-1;
        if(after!=null){var v=j.queryForList("select version from commercial_visit_history where visit_id=? and id=?",Long.class,id,after);if(v.size()!=1)throw bad();boundary=v.getFirst();}
        var rows=j.query("select * from commercial_visit_history where visit_id=? and version>? order by version limit ?",(r,n)->new History(r.getObject("id",UUID.class),r.getLong("version"),r.getString("action"),r.getTimestamp("old_start")==null?null:r.getTimestamp("old_start").toInstant(),r.getTimestamp("new_start").toInstant(),r.getObject("old_duration",Integer.class),r.getInt("new_duration"),r.getString("old_state")==null?null:State.valueOf(r.getString("old_state")),State.valueOf(r.getString("new_state")),r.getObject("actor_id",UUID.class),r.getTimestamp("occurred_at").toInstant()),id,boundary,limit+1);
        var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);
    });}
}


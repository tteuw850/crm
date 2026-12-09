package com.atlantic.crm.opportunity;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.opportunity.OpportunityModel.*;
import static com.atlantic.crm.opportunity.OpportunityErrors.*;

public final class JdbcOpportunityRepository {
    private final JdbcTemplate jdbc;
    public JdbcOpportunityRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    record Access(UUID userId,long authzVersion,String role,Scope scope,UUID teamId,Set<String> capabilities){
        Access{capabilities=Set.copyOf(capabilities);}
    }
    void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive()||
        !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))throw unavailable();}
    void lockIdentity(UUID user){
        tx();if(jdbc.queryForList("select id from roles where code='MASTER' and active=true for update",UUID.class).size()!=1)throw unavailable();
        if(jdbc.queryForList("select id from users where id=? for update",UUID.class,user).size()!=1)throw unauthorized();
    }
    Access access(UUID user,long authz){
        tx();var roles=jdbc.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null"+
            " join roles r on r.id=ur.role_id and r.active=true where u.id=? and u.status='ACTIVE' and u.authz_version=?"+
            " and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,user,authz);
        if(roles.size()!=1)throw unauthorized();String role=roles.getFirst();
        Scope scope=switch(role){case "MASTER"->Scope.GLOBAL;case "SUPERVISOR"->Scope.TEAM;case "SELLER_INTERNAL","SELLER_EXTERNAL"->Scope.OWN;default->throw forbidden();};
        var teams=teams(user);if(teams.size()>1||(scope!=Scope.GLOBAL&&teams.size()!=1))throw forbidden();
        var caps=jdbc.queryForList("select p.code from permissions p join role_permissions rp on rp.permission_id=p.id"+
            " join roles r on r.id=rp.role_id where r.code=? and r.active=true and rp.revoked_at is null",String.class,role);
        return new Access(user,authz,role,scope,teams.isEmpty()?null:teams.getFirst(),new HashSet<>(caps));
    }
    private List<UUID> teams(UUID user){return jdbc.queryForList("select t.id from teams t join team_members tm on tm.team_id=t.id"+
        " where tm.user_id=? and tm.left_at is null and t.active=true order by t.id",UUID.class,user);}
    UUID destinationTeam(UUID user){
        var ts=teams(user);if(ts.size()!=1)throw missing();return ts.getFirst();
    }
    boolean eligible(UUID user,UUID team){
        tx();if(user==null||team==null)return false;
        var rows=jdbc.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null"+
            " join roles r on r.id=ur.role_id and r.active=true join seller_profiles sp on sp.user_id=u.id and sp.active=true"+
            " where u.id=? and u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL'))"+
            " and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,user);
        return rows.size()==1&&teams(user).equals(List.of(team));
    }
    private static String scope(Access a,List<Object> args){
        return switch(a.scope()){case GLOBAL->"";case TEAM->{args.add(a.teamId());yield " and o.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and o.team_id=? and o.assignee_id=?";}};
    }
    private static View row(ResultSet r,int n)throws SQLException{
        Timestamp closed=r.getTimestamp("closed_at");
        return new View(r.getObject("id",UUID.class),r.getString("title"),r.getString("stage"),Outcome.valueOf(r.getString("outcome")),r.getString("loss_reason"),
            r.getObject("assignee_id",UUID.class),r.getObject("team_id",UUID.class),r.getObject("customer_id",UUID.class),r.getObject("lead_id",UUID.class),
            r.getBigDecimal("estimated_value"),r.getObject("expected_close_date",java.time.LocalDate.class),r.getString("next_action"),r.getObject("next_action_date",java.time.LocalDate.class),
            r.getLong("version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant(),closed==null?null:closed.toInstant());
    }
    View visible(Access a,UUID id,boolean lock){
        tx();List<Object> args=new ArrayList<>();args.add(id);
        var rows=jdbc.query("select o.* from opportunities o where o.id=?"+scope(a,args)+(lock?" for update of o":""),JdbcOpportunityRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<View> list(Access a,Filter f,UUID after){
        tx();List<Object> args=new ArrayList<>();String sql="select o.* from opportunities o where true"+scope(a,args);
        if(f.q()!=null){sql+=" and strpos(lower(o.title),?)>0";args.add(f.q());}
        if(f.stage()!=null){sql+=" and o.stage=?";args.add(f.stage());}
        if(f.outcome()!=null){sql+=" and o.outcome=?";args.add(f.outcome().name());}
        if(after!=null){sql+=" and o.id>?";args.add(after);}args.add(f.limit()+1);
        return jdbc.query(sql+" order by o.id limit ?",JdbcOpportunityRepository::row,args.toArray());
    }
    UUID insert(Access a,Create c,UUID assignee,Instant now){
        tx();UUID id=UUID.randomUUID();Data d=c.data();
        jdbc.update("insert into opportunities(id,title,stage,outcome,assignee_id,team_id,customer_id,lead_id,estimated_value,expected_close_date,next_action,next_action_date,version,created_at,updated_at)"+
            " values(?,?,?,'OPEN',?,?,?,?,?,?,?,?,0,?,?)",id,d.title(),c.stage(),assignee,a.teamId(),c.customerId(),c.leadId(),d.estimatedValue(),d.expectedCloseDate(),d.nextAction(),d.nextActionDate(),Timestamp.from(now),Timestamp.from(now));return id;
    }
    private void update(View v,Instant now,String fields,Object...values){
        tx();List<Object> args=new ArrayList<>(Arrays.asList(values));args.add(Timestamp.from(now));args.add(v.id());args.add(v.version());
        if(jdbc.update("update opportunities set "+fields+",version=version+1,updated_at=? where id=? and version=?",args.toArray())!=1)throw conflict("VERSION_CONFLICT");
    }
    void patch(View v,Data d,Instant now){update(v,now,"title=?,estimated_value=?,expected_close_date=?,next_action=?,next_action_date=?",d.title(),d.estimatedValue(),d.expectedCloseDate(),d.nextAction(),d.nextActionDate());}
    void assign(View v,UUID dest,Instant now){update(v,now,"assignee_id=?",dest);}
    void links(View v,UUID customer,UUID lead,Instant now){update(v,now,"customer_id=?,lead_id=?",customer,lead);}
    void stage(View v,String stage,Instant now){update(v,now,"stage=?",stage);}
    void close(View v,Outcome outcome,String reason,Instant now){update(v,now,"outcome=?,loss_reason=?,closed_at=?",outcome.name(),reason,Timestamp.from(now));}
    void history(UUID id,long version,String from,String to,Outcome before,Outcome after,String reason,UUID actor,Instant now){
        tx();jdbc.update("insert into opportunity_stage_history(id,opportunity_id,version,from_stage,to_stage,from_outcome,to_outcome,loss_reason,actor_id,occurred_at) values(?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID(),id,version,from,to,before==null?null:before.name(),after.name(),reason,actor,Timestamp.from(now));
    }
    List<Movement> history(UUID id,UUID after,int limit){
        tx();long boundary=-1;
        if(after!=null){var rows=jdbc.queryForList("select version from opportunity_stage_history where opportunity_id=? and id=?",Long.class,id,after);if(rows.size()!=1)throw bad();boundary=rows.getFirst();}
        return jdbc.query("select * from opportunity_stage_history where opportunity_id=? and version>? order by version limit ?",
            (r,n)->new Movement(r.getObject("id",UUID.class),r.getLong("version"),r.getString("from_stage"),r.getString("to_stage"),
                r.getString("from_outcome")==null?null:Outcome.valueOf(r.getString("from_outcome")),Outcome.valueOf(r.getString("to_outcome")),r.getString("loss_reason"),r.getObject("actor_id",UUID.class),r.getTimestamp("occurred_at").toInstant()),id,boundary,limit+1);
    }
    boolean customerVisible(Access a,UUID team,UUID owner,UUID id,boolean lock){
        tx();if(id==null||owner==null||team==null)return false;
        List<Object> args=new ArrayList<>(List.of(id,team,owner));String sql="select id from customers where id=? and active=true and team_id=? and owner_user_id=?";
        if(a.scope()!=Scope.GLOBAL){sql+=" and team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and owner_user_id=?";args.add(a.userId());}
        return jdbc.queryForList(sql+(lock?" for update":""),UUID.class,args.toArray()).size()==1;
    }
    record LeadReference(UUID id,UUID customerId){}
    Optional<LeadReference> leadVisible(Access a,UUID team,UUID owner,UUID id,boolean lock){
        tx();if(id==null||owner==null||team==null)return Optional.empty();
        List<Object> args=new ArrayList<>(List.of(id,team,owner));String sql="select id,customer_id from leads where id=? and team_id=? and assignee_id=?";
        if(a.scope()!=Scope.GLOBAL){sql+=" and team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and assignee_id=?";args.add(a.userId());}
        return jdbc.query(sql+(lock?" for update":""),(r,n)->new LeadReference(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),args.toArray()).stream().findFirst();
    }
}

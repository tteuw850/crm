package com.atlantic.crm.lead;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.lead.LeadModel.*;
import static com.atlantic.crm.lead.LeadErrors.*;

public final class JdbcLeadRepository {
    private final JdbcTemplate jdbc;
    public JdbcLeadRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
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
    boolean eligible(UUID user,UUID team){
        tx();if(user==null||team==null)return false;
        var rows=jdbc.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null"+
            " join roles r on r.id=ur.role_id and r.active=true join seller_profiles sp on sp.user_id=u.id and sp.active=true"+
            " where u.id=? and u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL'))"+
            " and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,user);
        return rows.size()==1&&teams(user).equals(List.of(team));
    }
    private static String scope(Access a,List<Object> args){
        return switch(a.scope()){case GLOBAL->"";case TEAM->{args.add(a.teamId());yield " and l.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and l.team_id=? and l.assignee_id=?";}};
    }
    static View row(ResultSet r,int n)throws SQLException{
        return new View(r.getObject("id",UUID.class),r.getString("name"),r.getString("phone"),r.getString("email"),
            r.getString("interest"),r.getString("origin"),State.valueOf(r.getString("state")),r.getString("classification"),
            r.getObject("assignee_id",UUID.class),r.getObject("team_id",UUID.class),r.getObject("customer_id",UUID.class),
            r.getLong("version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    }
    View visible(Access a,UUID id,boolean lock){
        tx();List<Object> args=new ArrayList<>();args.add(id);
        String sql="select l.* from leads l where l.id=? and l.assignee_id is not null"+scope(a,args);
        var rows=jdbc.query(sql+(lock?" for update of l":""),JdbcLeadRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    /** For queue action/replay only. Never returned as detail before assignment. */
    View queueAction(Access a,UUID id){
        tx();if(a.teamId()==null)throw missing();
        var rows=jdbc.query("select l.* from leads l where l.id=? and l.team_id=? for update of l",JdbcLeadRepository::row,id,a.teamId());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<View> list(Access a,Filter f,UUID after){
        tx();List<Object> args=new ArrayList<>();String sql="select l.* from leads l where l.assignee_id is not null"+scope(a,args);
        if(f.q()!=null){sql+=" and (strpos(lower(l.name),?)>0 or strpos(l.phone,?)>0 or strpos(coalesce(lower(l.email),''),?)>0)";for(int i=0;i<3;i++)args.add(f.q());}
        if(f.state()!=null){sql+=" and l.state=?";args.add(f.state().name());}
        if(f.classification()!=null){sql+=" and l.classification=?";args.add(f.classification());}
        if(after!=null){sql+=" and l.id>?";args.add(after);}args.add(f.limit()+1);
        return jdbc.query(sql+" order by l.id limit ?",JdbcLeadRepository::row,args.toArray());
    }
    List<QueueItem> queue(Access a,QueueFilter f,UUID after){
        tx();List<Object> args=new ArrayList<>();args.add(a.teamId());
        String sql="select id,team_id,version,created_at from leads where team_id=? and assignee_id is null and state='WAITING'";
        if(after!=null){sql+=" and id>?";args.add(after);}args.add(f.limit()+1);
        return jdbc.query(sql+" order by id limit ?",(r,n)->new QueueItem(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getLong(3),r.getTimestamp(4).toInstant()),args.toArray());
    }
    UUID insert(Access a,Create c,Instant now){
        tx();UUID id=UUID.randomUUID();jdbc.update("insert into leads(id,name,phone,email,interest,origin,state,team_id,version,created_at,updated_at)"+
            " values(?,?,?,?,?,?,'WAITING',?,0,?,?)",id,c.name(),c.phone(),c.email(),c.interest(),c.origin(),a.teamId(),Timestamp.from(now),Timestamp.from(now));return id;
    }
    private void update(View v,Instant now,String fields,Object...values){
        tx();List<Object> args=new ArrayList<>(Arrays.asList(values));args.add(Timestamp.from(now));args.add(v.id());args.add(v.version());
        if(jdbc.update("update leads set "+fields+",version=version+1,updated_at=? where id=? and version=?",args.toArray())!=1)throw conflict("VERSION_CONFLICT");
    }
    void patch(View v,Create c,Instant now){update(v,now,"name=?,phone=?,email=?,interest=?,origin=?",c.name(),c.phone(),c.email(),c.interest(),c.origin());}
    void assign(View v,UUID dest,Instant now){update(v,now,"assignee_id=?",dest);}
    void classify(View v,String code,Instant now){update(v,now,"classification=?",code);}
    void state(View v,State state,Instant now){update(v,now,"state=?",state.name());}
    void link(View v,UUID customer,Instant now){update(v,now,"customer_id=?",customer);}
    boolean customerVisible(Access a,View lead,UUID id,boolean lock){
        tx();if(id==null||lead.assigneeId()==null)return false;
        List<Object> args=new ArrayList<>(List.of(id,lead.teamId(),lead.assigneeId()));
        String sql="select id from customers where id=? and active=true and team_id=? and owner_user_id=?";
        if(a.scope()!=Scope.GLOBAL){sql+=" and team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and owner_user_id=?";args.add(a.userId());}
        return jdbc.queryForList(sql+(lock?" for update":""),UUID.class,args.toArray()).size()==1;
    }
}

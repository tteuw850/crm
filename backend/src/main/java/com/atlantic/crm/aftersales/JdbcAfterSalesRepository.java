package com.atlantic.crm.aftersales;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
import static com.atlantic.crm.aftersales.AfterSalesErrors.*;

public final class JdbcAfterSalesRepository {
    private final JdbcTemplate jdbc;
    public JdbcAfterSalesRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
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
    UUID destinationTeam(UUID user){var rows=teams(user);if(rows.size()!=1)throw missing();return rows.getFirst();}
    boolean eligible(UUID user,UUID team){
        tx();if(user==null||team==null)return false;
        var rows=jdbc.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null"+
            " join roles r on r.id=ur.role_id and r.active=true join seller_profiles sp on sp.user_id=u.id and sp.active=true"+
            " where u.id=? and u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL'))"+
            " and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,user);
        return rows.size()==1&&teams(user).equals(List.of(team));
    }
    private static String scope(Access a,List<Object> args){
        return switch(a.scope()){case GLOBAL->"";case TEAM->{args.add(a.teamId());yield " and p.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and p.team_id=? and p.owner_id=?";}};
    }
    private static View row(ResultSet r,int n)throws SQLException{
        return new View(r.getObject("id",UUID.class),r.getObject("sale_id",UUID.class),r.getObject("customer_id",UUID.class),r.getObject("owner_id",UUID.class),r.getObject("team_id",UUID.class),r.getObject("responsible_id",UUID.class),r.getString("order_reference"),r.getString("title"),State.valueOf(r.getString("state")),new Tracking(r.getString("carrier"),r.getString("tracking_code"),r.getString("tracking_status")),r.getLong("version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    }
    View visible(Access a,UUID id,boolean lock){
        tx();List<Object> args=new ArrayList<>();args.add(id);var rows=jdbc.query("select p.* from aftersales_cases p where p.id=?"+scope(a,args)+(lock?" for update of p":""),JdbcAfterSalesRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    boolean customerVisible(Access a,UUID customer,UUID team,UUID owner,boolean lock){
        tx();List<Object> args=new ArrayList<>(List.of(customer,team,owner));
        String sql="select id from customers where id=? and team_id=? and owner_user_id=? and active=true";
        if(a.scope()!=Scope.GLOBAL){sql+=" and team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and owner_user_id=?";args.add(a.userId());}
        return jdbc.queryForList(sql+(lock?" for update":""),UUID.class,args.toArray()).size()==1;
    }
    List<View> list(Access a,Filter f,UUID after,int size){
        tx();List<Object> args=new ArrayList<>();String sql="select p.* from aftersales_cases p where true"+scope(a,args);
        if(f.q()!=null){sql+=" and strpos(lower(p.title),?)>0";args.add(f.q());}
        if(f.state()!=null){sql+=" and p.state=?";args.add(f.state().name());}
        if(f.responsibleId()!=null){sql+=" and p.responsible_id=?";args.add(f.responsibleId());}
        if(after!=null){sql+=" and p.id>?";args.add(after);}args.add(size);
        return jdbc.query(sql+" order by p.id limit ?",JdbcAfterSalesRepository::row,args.toArray());
    }
    UUID insert(Access a,Create c,Instant now){
        tx();UUID id=UUID.randomUUID();jdbc.update("insert into aftersales_cases(id,sale_id,customer_id,owner_id,team_id,responsible_id,order_reference,title,state,version,created_at,updated_at) values(?,?,?,?,?,?,?,?,'PENDING',0,?,?)",id,c.saleId(),c.customerId(),c.ownerId(),a.teamId(),c.responsibleId(),c.orderReference(),c.title(),Timestamp.from(now),Timestamp.from(now));return id;
    }
    private void update(View v,Instant now,String fields,Object...values){
        tx();List<Object> args=new ArrayList<>(Arrays.asList(values));args.add(Timestamp.from(now));args.add(v.id());args.add(v.version());
        if(jdbc.update("update aftersales_cases set "+fields+",version=version+1,updated_at=? where id=? and version=?",args.toArray())!=1)throw conflict("VERSION_CONFLICT");
    }
    void patch(View v,String title,Instant now){update(v,now,"title=?",title);}
    void state(View v,State state,Instant now){update(v,now,"state=?",state.name());}
    void assign(View v,UUID responsible,Instant now){update(v,now,"responsible_id=?",responsible);}
    void track(View v,Tracking t,Instant now){update(v,now,"carrier=?,tracking_code=?,tracking_status=?",t.carrier(),t.trackingCode(),t.trackingStatus());}
    void history(View v,String action,State previous,UUID actor,Instant now){
        tx();jdbc.update("insert into aftersales_history(id,case_id,version,action,from_state,to_state,responsible_id,tracking_status,actor_id,occurred_at) values(?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),v.id(),v.version(),action,previous==null?null:previous.name(),v.state().name(),v.responsibleId(),v.tracking().trackingStatus(),actor,Timestamp.from(now));
    }
    List<History> history(UUID id,UUID after,int limit){
        tx();List<Object> args=new ArrayList<>();args.add(id);String sql="select * from aftersales_history where case_id=?";
        if(after!=null){sql+=" and version>(select version from aftersales_history where case_id=? and id=?)";args.add(id);args.add(after);}args.add(limit+1);
        return jdbc.query(sql+" order by version limit ?",(r,n)->new History(r.getObject("id",UUID.class),r.getLong("version"),r.getString("action"),r.getString("from_state")==null?null:State.valueOf(r.getString("from_state")),State.valueOf(r.getString("to_state")),r.getObject("responsible_id",UUID.class),r.getString("tracking_status"),r.getObject("actor_id",UUID.class),r.getTimestamp("occurred_at").toInstant()),args.toArray());
    }
}

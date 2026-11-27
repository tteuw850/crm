package com.atlantic.crm.equipment;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.equipment.EquipmentModel.*;
import static com.atlantic.crm.equipment.EquipmentErrors.*;
import static com.atlantic.crm.customer.CustomerPolicy.Scope;

/** Customer scope is evaluated against the current customer row, never a copied owner. */
public final class JdbcEquipmentRepository {
    private final JdbcTemplate jdbc;
    public JdbcEquipmentRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    record Access(UUID userId,long authzVersion,String role,Scope scope,UUID teamId,Set<String> capabilities) {
        Access { capabilities=Set.copyOf(capabilities); }
    }
    void requireTx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))throw unavailable();
    }
    void lockIdentity(UUID user){
        requireTx();
        if(jdbc.query("select id from roles where code='MASTER' and active=true for update",(rs,n)->rs.getObject(1,UUID.class)).size()!=1)throw unavailable();
        if(jdbc.query("select id from users where id=? for update",(rs,n)->rs.getObject(1,UUID.class),user).size()!=1)throw unauthorized();
    }
    Access access(UUID user,long authz){
        requireTx();
        var roles=jdbc.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null"+
            " join roles r on r.id=ur.role_id and r.active=true where u.id=? and u.status='ACTIVE' and u.authz_version=?"+
            " and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,user,authz);
        if(roles.size()!=1)throw unauthorized();
        String role=roles.getFirst();Scope scope=switch(role){case "MASTER"->Scope.GLOBAL;case "SUPERVISOR"->Scope.TEAM;
            case "SELLER_INTERNAL","SELLER_EXTERNAL"->Scope.OWN;default->throw forbidden();};
        var teams=jdbc.query("select t.id from teams t join team_members tm on tm.team_id=t.id where tm.user_id=?"+
            " and tm.left_at is null and t.active=true order by t.id",(rs,n)->rs.getObject(1,UUID.class),user);
        if(teams.size()>1||(scope!=Scope.GLOBAL&&teams.size()!=1))throw forbidden();
        Set<String> caps=new HashSet<>(jdbc.queryForList("select p.code from permissions p join role_permissions rp on rp.permission_id=p.id"+
            " join roles r on r.id=rp.role_id where r.code=? and r.active=true and rp.revoked_at is null",String.class,role));
        return new Access(user,authz,role,scope,teams.isEmpty()?null:teams.getFirst(),caps);
    }
    private static String scoped(Access a,List<Object> args){
        String sql=switch(a.scope()){
            case GLOBAL->"";
            case TEAM->{args.add(a.teamId());yield " and c.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and c.team_id=? and c.owner_user_id=?";}
        };
        return sql+" and c.active=true";
    }
    private static final String SELECT="select e.id,e.customer_id,e.model,e.serial,e.created_at from equipment e join customers c on c.id=e.customer_id where true";
    private static View row(ResultSet rs,int n)throws SQLException{
        return new View(rs.getObject("id",UUID.class),rs.getObject("customer_id",UUID.class),rs.getString("model"),rs.getString("serial"),rs.getTimestamp("created_at").toInstant());
    }
    void requireCustomer(Access a,UUID customer,boolean lock){
        requireTx();List<Object> args=new ArrayList<>();String sql="select c.id from customers c where true"+scoped(a,args)+" and c.id=?";args.add(customer);
        if(jdbc.query(sql+(lock?" for update of c":""),(rs,n)->rs.getObject(1,UUID.class),args.toArray()).size()!=1)throw missing();
    }
    View get(Access a,UUID id,boolean lock){
        requireTx();List<Object> args=new ArrayList<>();String sql=SELECT+scoped(a,args)+" and e.id=?";args.add(id);
        var rows=jdbc.query(sql+(lock?" for update of c,e":""),JdbcEquipmentRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<View> search(Access a,Filter f,UUID after){
        requireTx();List<Object> args=new ArrayList<>();String sql=SELECT+scoped(a,args);
        if(f.customerId()!=null){sql+=" and c.id=?";args.add(f.customerId());}
        if(f.model()!=null){sql+=" and strpos(lower(e.model),?)>0";args.add(f.model());}
        if(f.serial()!=null){sql+=" and e.serial=?";args.add(f.serial());}
        if(after!=null){sql+=" and e.id>?";args.add(after);}
        args.add(f.limit()+1);
        return jdbc.query(sql+" order by e.id limit ?",JdbcEquipmentRepository::row,args.toArray());
    }
    UUID insert(Register data,Instant now){
        requireTx();UUID id=UUID.randomUUID();
        if(jdbc.update("insert into equipment(id,customer_id,model,serial,created_at) values(?,?,?,?,?)",
            id,data.customerId(),data.model(),data.serial(),Timestamp.from(now))!=1)throw unavailable();
        return id;
    }
}

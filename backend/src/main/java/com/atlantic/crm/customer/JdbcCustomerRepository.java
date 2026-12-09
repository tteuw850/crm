package com.atlantic.crm.customer;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.customer.CustomerDtos.*;
import static com.atlantic.crm.customer.CustomerErrors.*;
import static com.atlantic.crm.customer.CustomerPolicy.Scope;

/** Scoped SQL; all calls use the same transaction and identity lock order as A103. */
public final class JdbcCustomerRepository {
    private final JdbcTemplate jdbc;
    public JdbcCustomerRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    record Access(UUID userId,long authzVersion,String role,Scope scope,UUID teamId,Set<String> capabilities) {
        Access { capabilities=Set.copyOf(capabilities); }
    }
    record Row(CustomerEntity entity,boolean favorite) {}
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
    private static String scoped(Access a,List<Object> args,boolean inactive){
        String sql=switch(a.scope()){
            case GLOBAL->"";
            case TEAM->{args.add(a.teamId());yield " and c.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and c.team_id=? and c.owner_user_id=?";}
        };
        return sql+(inactive?"":" and c.active=true");
    }
    private static final String SELECT="select c.*,exists(select 1 from customer_favorites f where f.customer_id=c.id and f.user_id=?) as favorite from customers c where true";
    private static Row row(ResultSet rs,int n)throws SQLException{
        CustomerEntity e=new CustomerEntity();e.id=rs.getObject("id",UUID.class);e.kind=Kind.valueOf(rs.getString("kind"));e.name=rs.getString("name");
        e.email=rs.getString("email");e.phone=rs.getString("phone");e.document=rs.getString("document");e.city=rs.getString("city");e.uf=rs.getString("uf");
        e.active=rs.getBoolean("active");e.ownerUserId=rs.getObject("owner_user_id",UUID.class);e.teamId=rs.getObject("team_id",UUID.class);
        e.version=rs.getLong("version");e.createdAt=rs.getTimestamp("created_at").toInstant();e.updatedAt=rs.getTimestamp("updated_at").toInstant();
        return new Row(e,rs.getBoolean("favorite"));
    }
    Row get(Access a,UUID id,boolean inactive,boolean lock){
        requireTx();List<Object> args=new ArrayList<>();args.add(a.userId());String sql=SELECT+scoped(a,args,inactive)+" and c.id=?";args.add(id);
        var rows=jdbc.query(sql+(lock?" for update of c":""),JdbcCustomerRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<Row> list(Access a,Filter f,UUID after){
        requireTx();List<Object> args=new ArrayList<>();args.add(a.userId());String sql=SELECT+scoped(a,args,f.includeInactive());
        if(f.q()!=null){sql+=" and (strpos(lower(c.name),?)>0 or strpos(coalesce(lower(c.email),''),?)>0 or strpos(coalesce(lower(c.city),''),?)>0 or strpos(coalesce(c.phone,''),?)>0)";
            for(int i=0;i<4;i++)args.add(f.q());}
        if(f.city()!=null){sql+=" and lower(c.city)=?";args.add(f.city());}
        if(f.uf()!=null){sql+=" and c.uf=?";args.add(f.uf());}
        if(f.kind()!=null){sql+=" and c.kind=?";args.add(f.kind().name());}
        if(f.favoriteOnly()){sql+=" and exists(select 1 from customer_favorites f where f.customer_id=c.id and f.user_id=?)";args.add(a.userId());}
        if(after!=null){sql+=" and c.id>?";args.add(after);}
        args.add(f.limit()+1);return jdbc.query(sql+" order by c.id limit ?",JdbcCustomerRepository::row,args.toArray());
    }
    Access portfolio(Access actor,UUID owner,UUID team){
        requireTx();if(owner==null||team==null||actor.scope()!=Scope.GLOBAL||!"MASTER".equals(actor.role()))throw forbidden();
        var eligible=jdbc.queryForList("""
            select t.id from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active join seller_profiles sp on sp.user_id=u.id and sp.active
            join team_members tm on tm.user_id=u.id and tm.left_at is null join teams t on t.id=tm.team_id and t.active
            where u.id=? and u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL'))
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
            and (select count(*) from team_members x join teams y on y.id=x.team_id and y.active where x.user_id=u.id and x.left_at is null)=1
            for update of u,sp,t
            """,UUID.class,owner);
        if(eligible.size()!=1||!team.equals(eligible.getFirst()))throw missing();
        return new Access(owner,actor.authzVersion(),actor.role(),Scope.GLOBAL,team,actor.capabilities());
    }
    void verifyPortfolioUnique(Access destination,Create c){
        requireTx();
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from customers where active and team_id=? and owner_user_id=? and
            ((?::text is not null and email=?) or (?::text is not null and phone=?) or (?::text is not null and document=?))
            union all select 1 from leads where team_id=? and assignee_id=? and
            ((?::text is not null and phone=?) or (?::text is not null and email=?)))
            """,Boolean.class,destination.teamId(),destination.userId(),c.email(),c.email(),c.phone(),c.phone(),c.document(),c.document(),
            destination.teamId(),destination.userId(),c.phone(),c.phone(),c.email(),c.email())))throw conflict("DUPLICATE_OR_CONFLICT");
    }
    CustomerEntity insert(Access a,Create c,Instant now){
        requireTx();if(a.teamId()==null)throw forbidden();UUID id=UUID.randomUUID();
        jdbc.update("insert into customers(id,kind,name,email,phone,document,city,uf,active,owner_user_id,team_id,version,created_at,updated_at)"+
            " values(?,?,?,?,?,?,?,?,true,?,?,0,?,?)",id,c.kind().name(),c.name(),c.email(),c.phone(),c.document(),c.city(),c.uf(),
            a.userId(),a.teamId(),Timestamp.from(now),Timestamp.from(now));
        return get(a,id,false,true).entity();
    }
    void update(CustomerEntity e,Create n,Instant now){
        requireTx();if(jdbc.update("update customers set kind=?,name=?,email=?,phone=?,document=?,city=?,uf=?,version=version+1,updated_at=?"+
            " where id=? and version=?",n.kind().name(),n.name(),n.email(),n.phone(),n.document(),n.city(),n.uf(),Timestamp.from(now),e.id,e.version)!=1)
            throw conflict("VERSION_CONFLICT");
    }
    boolean favorite(UUID user,UUID customer,boolean value,Instant now){
        requireTx();
        return (value?jdbc.update("insert into customer_favorites(user_id,customer_id,created_at) values(?,?,?) on conflict do nothing",user,customer,Timestamp.from(now)):
            jdbc.update("delete from customer_favorites where user_id=? and customer_id=?",user,customer))==1;
    }
    void history(UUID customer,long version,List<String> fields,UUID actor,Instant now,String action){
        requireTx();jdbc.update("insert into customer_history(id,customer_id,version,changed_fields,actor_id,occurred_at,action) values(?,?,?,?,?,?,?)",
            UUID.randomUUID(),customer,version,String.join(",",fields),actor,Timestamp.from(now),action);
    }
    List<History> history(UUID customer,UUID after,int limit){
        requireTx();long boundary=-1;
        if(after!=null){var rows=jdbc.queryForList("select version from customer_history where customer_id=? and id=?",Long.class,customer,after);
            if(rows.size()!=1)throw bad();boundary=rows.getFirst();}
        return jdbc.query("select id,version,changed_fields,actor_id,occurred_at,action from customer_history where customer_id=? and version>? order by version limit ?",
            (rs,n)->new History(rs.getObject(1,UUID.class),rs.getLong(2),List.of(rs.getString(3).split(",")),rs.getObject(4,UUID.class),rs.getTimestamp(5).toInstant(),rs.getString(6)),customer,boundary,limit+1);
    }
    static View view(Row r){CustomerEntity e=r.entity();return new View(e.id,e.kind,e.name,e.email,e.phone,e.document,e.city,e.uf,e.active,e.ownerUserId,e.teamId,e.version,e.createdAt,e.updatedAt,r.favorite());}
}

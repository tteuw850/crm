package com.atlantic.crm.task;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.task.TaskModel.*;
import static com.atlantic.crm.task.TaskPolicy.*;

public final class JdbcTaskRepository {
    private final JdbcTemplate j;
    public JdbcTaskRepository(JdbcTemplate j){this.j=Objects.requireNonNull(j);}
    private void tx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(j.getDataSource())))throw unavailable();
    }
    void lockIdentity(UUID id){
        tx();
        if(j.queryForList("select id from roles where code='MASTER' and active=true for update",UUID.class).size()!=1)throw unavailable();
        if(j.queryForList("select id from users where id=? for update",UUID.class,id).size()!=1)throw unauthorized();
    }
    Actor actor(UUID id,long authz){
        tx();
        var roles=j.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null join roles r on r.id=ur.role_id and r.active where u.id=? and u.status='ACTIVE' and u.authz_version=? and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,id,authz);
        if(roles.size()!=1)throw unauthorized();
        var teams=j.queryForList("select t.id from teams t join team_members m on m.team_id=t.id where m.user_id=? and m.left_at is null and t.active",UUID.class,id);
        if(teams.size()>1)throw forbidden();
        var caps=j.queryForList("select p.code from permissions p join role_permissions rp on rp.permission_id=p.id join roles r on r.id=rp.role_id where r.code=? and r.active and rp.revoked_at is null",String.class,roles.getFirst());
        return new Actor(id,authz,roles.getFirst(),teams.isEmpty()?null:teams.getFirst(),new HashSet<>(caps));
    }
    UUID assigneeTeam(UUID id){
        tx();
        var teams=j.queryForList("select t.id from users u join team_members m on m.user_id=u.id and m.left_at is null join teams t on t.id=m.team_id and t.active where u.id=? and u.status='ACTIVE' and (select count(*) from user_roles ur where ur.user_id=u.id and ur.revoked_at is null)=1 and exists(select 1 from user_roles ur join roles r on r.id=ur.role_id and r.active where ur.user_id=u.id and ur.revoked_at is null)",UUID.class,id);
        if(teams.size()!=1)throw missing();
        return teams.getFirst();
    }
    boolean customerVisible(Actor a,UUID customer,UUID team,Scope scope){
        tx();
        if(!a.capabilities().contains("customer.read"))return false;
        List<Object> args=new ArrayList<>(List.of(customer,team));
        String sql="select id from customers where id=? and team_id=? and active";
        if(scope==Scope.OWN){sql+=" and owner_user_id=?";args.add(a.id());}
        if(scope!=Scope.GLOBAL&&!Objects.equals(a.teamId(),team))return false;
        return j.queryForList(sql,UUID.class,args.toArray()).size()==1;
    }
    record Row(UUID id,Draft draft,UUID team,Status status,long version,Instant createdAt,Instant updatedAt){}
    private static Row row(ResultSet r,int n)throws SQLException{
        return new Row(r.getObject("id",UUID.class),new Draft(r.getString("title"),r.getString("description"),
            r.getObject("assignee_id",UUID.class),Priority.valueOf(r.getString("priority")),r.getTimestamp("due_at").toInstant(),
            r.getObject("customer_id",UUID.class)),r.getObject("team_id",UUID.class),Status.valueOf(r.getString("status")),
            r.getLong("version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    }
    private static String scope(Actor a,Scope scope,List<Object> args){
        return switch(scope){
            case GLOBAL -> "";
            case TEAM -> {args.add(a.teamId());yield " and team_id=?";}
            case OWN -> {args.add(a.teamId());args.add(a.id());yield " and team_id=? and assignee_id=?";}
        };
    }
    Row get(Actor a,Scope scope,UUID id,boolean lock){
        tx();if(id==null)throw bad();var args=new ArrayList<Object>();String sql="select * from tasks where true"+scope(a,scope,args)+" and id=?";
        args.add(id);var rows=j.query(sql+(lock?" for update":""),JdbcTaskRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<Row> list(Actor a,Scope scope,Filter f,UUID after,Instant now){
        tx();var args=new ArrayList<Object>();String sql="select * from tasks where true"+scope(a,scope,args);
        if(f.q()!=null){sql+=" and (strpos(lower(title),?)>0 or strpos(lower(coalesce(description,'')),?)>0)";args.add(f.q());args.add(f.q());}
        if(f.status()!=null){sql+=" and status=?";args.add(f.status().name());}
        if(f.assigneeId()!=null){sql+=" and assignee_id=?";args.add(f.assigneeId());}
        if(f.priority()!=null){sql+=" and priority=?";args.add(f.priority().name());}
        if(f.overdue()!=null){sql+=f.overdue()?" and (status='OPEN' and due_at<?)":" and not (status='OPEN' and due_at<?)";args.add(Timestamp.from(now));}
        if(after!=null){sql+=" and id>?";args.add(after);}
        args.add(f.limit()+1);return j.query(sql+" order by id limit ?",JdbcTaskRepository::row,args.toArray());
    }
    UUID insert(Draft d,UUID team,Instant now){
        tx();UUID id=UUID.randomUUID();
        j.update("insert into tasks(id,title,description,assignee_id,team_id,priority,due_at,status,customer_id,version,created_at,updated_at) values(?,?,?,?,?,?,?,'OPEN',?,0,?,?)",
            id,d.title(),d.description(),d.assigneeId(),team,d.priority().name(),Timestamp.from(d.dueAt()),d.customerId(),Timestamp.from(now),Timestamp.from(now));
        return id;
    }
    void update(Row old,Draft d,Status status,Instant now){
        tx();
        if(j.update("update tasks set title=?,description=?,assignee_id=?,priority=?,due_at=?,customer_id=?,status=?,version=version+1,updated_at=? where id=? and version=?",
            d.title(),d.description(),d.assigneeId(),d.priority().name(),Timestamp.from(d.dueAt()),d.customerId(),status.name(),Timestamp.from(now),old.id(),old.version())!=1)throw conflict("VERSION_CONFLICT");
    }
    void history(UUID task,long version,List<String> fields,UUID actor,Instant now,String action){
        tx();j.update("insert into task_history(id,task_id,version,changed_fields,actor_id,occurred_at,action) values(?,?,?,?,?,?,?)",UUID.randomUUID(),task,version,String.join(",",fields),actor,Timestamp.from(now),action);
    }
    List<History> history(UUID task,UUID after,int limit){
        tx();long boundary=-1;
        if(after!=null){var rows=j.queryForList("select version from task_history where task_id=? and id=?",Long.class,task,after);if(rows.size()!=1)throw bad();boundary=rows.getFirst();}
        return j.query("select id,version,changed_fields,actor_id,occurred_at,action from task_history where task_id=? and version>? order by version limit ?",
            (r,n)->new History(r.getObject(1,UUID.class),r.getLong(2),List.of(r.getString(3).split(",")),r.getObject(4,UUID.class),r.getTimestamp(5).toInstant(),r.getString(6)),task,boundary,limit+1);
    }
}

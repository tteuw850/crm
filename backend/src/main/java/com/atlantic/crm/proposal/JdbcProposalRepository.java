package com.atlantic.crm.proposal;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.proposal.ProposalModel.*;
import static com.atlantic.crm.proposal.ProposalErrors.*;

public final class JdbcProposalRepository {
    private final JdbcTemplate jdbc;
    public JdbcProposalRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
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
        return switch(a.scope()){case GLOBAL->"";case TEAM->{args.add(a.teamId());yield " and p.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and p.team_id=? and p.assignee_id=?";}};
    }
    record Header(UUID id,UUID assigneeId,UUID teamId,UUID customerId,UUID opportunityId,State state,long version,int revision,
        Integer sentRevision,Instant sentAt,Integer acceptedRevision,Instant acceptedAt,UUID acceptedBy,Instant createdAt,Instant updatedAt){}
    private static Instant instant(ResultSet r,String column)throws SQLException{Timestamp t=r.getTimestamp(column);return t==null?null:t.toInstant();}
    private static Header row(ResultSet r,int n)throws SQLException{
        return new Header(r.getObject("id",UUID.class),r.getObject("assignee_id",UUID.class),r.getObject("team_id",UUID.class),
            r.getObject("customer_id",UUID.class),r.getObject("opportunity_id",UUID.class),State.valueOf(r.getString("state")),r.getLong("version"),
            r.getInt("revision"),r.getObject("sent_revision",Integer.class),instant(r,"sent_at"),r.getObject("accepted_revision",Integer.class),
            instant(r,"accepted_at"),r.getObject("accepted_by",UUID.class),instant(r,"created_at"),instant(r,"updated_at"));
    }
    Header visible(Access a,UUID id,boolean lock){
        tx();List<Object> args=new ArrayList<>();args.add(id);
        var rows=jdbc.query("select p.* from proposals p where p.id=?"+scope(a,args)+(lock?" for update of p":""),JdbcProposalRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<Header> list(Access a,Filter f,UUID after){
        tx();List<Object> args=new ArrayList<>();String sql="select p.* from proposals p join proposal_revisions r on r.proposal_id=p.id and r.revision=p.revision where true"+scope(a,args);
        if(f.q()!=null){sql+=" and strpos(lower(r.title),?)>0";args.add(f.q());}
        if(f.state()!=null){sql+=" and p.state=?";args.add(f.state().name());}
        if(f.assigneeId()!=null){sql+=" and p.assignee_id=?";args.add(f.assigneeId());}
        if(after!=null){sql+=" and p.id>?";args.add(after);}args.add(f.limit()+1);
        return jdbc.query(sql+" order by p.id limit ?",JdbcProposalRepository::row,args.toArray());
    }
    Revision revision(UUID id,int revision){
        tx();var items=jdbc.query("select description,quantity,unit_value,subtotal from proposal_items where proposal_id=? and revision=? order by position",
            (r,n)->new Item(r.getString(1),r.getBigDecimal(2),r.getBigDecimal(3),r.getBigDecimal(4)),id,revision);
        var rows=jdbc.query("select * from proposal_revisions where proposal_id=? and revision=?",
            (r,n)->new Revision(revision,new Calculated(r.getString("title"),r.getObject("valid_until",java.time.LocalDate.class),items,
                r.getBigDecimal("subtotal"),r.getBigDecimal("discount"),r.getBigDecimal("total")),instant(r,"created_at"),r.getObject("created_by",UUID.class)),id,revision);
        if(rows.size()!=1)throw missing();if(items.isEmpty())throw unavailable();return rows.getFirst();
    }
    UUID insert(Access a,UUID owner,Create c,Calculated d,Instant now){
        tx();UUID id=UUID.randomUUID();
        jdbc.update("insert into proposals(id,assignee_id,team_id,customer_id,opportunity_id,state,version,revision,created_at,updated_at) values(?,?,?,?,?,'DRAFT',0,1,?,?)",
            id,owner,a.teamId(),c.customerId(),c.opportunityId(),Timestamp.from(now),Timestamp.from(now));
        snapshot(id,1,d,a.userId(),now);history(id,0,1,"CREATE",null,State.DRAFT,a.userId(),now);return id;
    }
    private void snapshot(UUID id,int revision,Calculated d,UUID actor,Instant now){
        tx();jdbc.update("insert into proposal_revisions(proposal_id,revision,title,valid_until,subtotal,discount,total,created_at,created_by) values(?,?,?,?,?,?,?,?,?)",
            id,revision,d.title(),d.validUntil(),d.subtotal(),d.discount(),d.total(),Timestamp.from(now),actor);
        int position=0;for(Item item:d.items())jdbc.update("insert into proposal_items(proposal_id,revision,position,description,quantity,unit_value,subtotal) values(?,?,?,?,?,?,?)",
            id,revision,++position,item.description(),item.quantity(),item.unitValue(),item.subtotal());
    }
    private void update(Header h,Instant now,String fields,Object...values){
        tx();List<Object> args=new ArrayList<>(Arrays.asList(values));args.add(Timestamp.from(now));args.add(h.id());args.add(h.version());args.add(h.revision());
        if(jdbc.update("update proposals set "+fields+",version=version+1,updated_at=? where id=? and version=? and revision=?",args.toArray())!=1)throw conflict("VERSION_CONFLICT");
    }
    void revise(Header h,Calculated d,UUID actor,Instant now){
        int next=h.revision()+1;snapshot(h.id(),next,d,actor,now);
        update(h,now,"revision=?,state='DRAFT',sent_revision=null,sent_at=null",next);
        history(h.id(),h.version()+1,next,"REVISE",h.state(),State.DRAFT,actor,now);
    }
    void state(Header h,State to,UUID actor,Instant now){
        if(to==State.WAITING)update(h,now,"state=?,sent_revision=?,sent_at=?",to.name(),h.revision(),Timestamp.from(now));
        else update(h,now,"state=?",to.name());
        history(h.id(),h.version()+1,h.revision(),"STATE",h.state(),to,actor,now);
    }
    void accept(Header h,UUID actor,Instant now){
        update(h,now,"state='ACCEPTED',accepted_revision=?,accepted_at=?,accepted_by=?",h.revision(),Timestamp.from(now),actor);
        history(h.id(),h.version()+1,h.revision(),"ACCEPT",h.state(),State.ACCEPTED,actor,now);
    }
    void history(UUID id,long version,int revision,String action,State from,State to,UUID actor,Instant now){
        tx();jdbc.update("insert into proposal_history(id,proposal_id,version,revision,action,from_state,to_state,actor_id,occurred_at) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID(),id,version,revision,action,from==null?null:from.name(),to.name(),actor,Timestamp.from(now));
    }
    List<History> history(UUID id,UUID after,int limit){
        tx();long boundary=-1;
        if(after!=null){var rows=jdbc.queryForList("select version from proposal_history where proposal_id=? and id=?",Long.class,id,after);if(rows.size()!=1)throw bad();boundary=rows.getFirst();}
        return jdbc.query("select * from proposal_history where proposal_id=? and version>? order by version limit ?",
            (r,n)->new History(r.getObject("id",UUID.class),r.getLong("version"),r.getInt("revision"),r.getString("action"),
                r.getString("from_state")==null?null:State.valueOf(r.getString("from_state")),State.valueOf(r.getString("to_state")),r.getObject("actor_id",UUID.class),instant(r,"occurred_at")),id,boundary,limit+1);
    }
    boolean customerVisible(Access a,UUID team,UUID owner,UUID id,boolean lock){
        tx();if(id==null||owner==null||team==null)return false;
        List<Object> args=new ArrayList<>(List.of(id,team,owner));String sql="select id from customers where id=? and active=true and team_id=? and owner_user_id=?";
        if(a.scope()!=Scope.GLOBAL){sql+=" and team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and owner_user_id=?";args.add(a.userId());}
        return jdbc.queryForList(sql+(lock?" for update":""),UUID.class,args.toArray()).size()==1;
    }
    record OpportunityReference(UUID id,UUID customerId){}
    Optional<OpportunityReference> opportunityVisible(Access a,UUID team,UUID owner,UUID id,boolean lock){
        tx();if(id==null||owner==null||team==null)return Optional.empty();
        List<Object> args=new ArrayList<>(List.of(id,team,owner));String sql="select id,customer_id from opportunities where id=? and team_id=? and assignee_id=?";
        if(a.scope()!=Scope.GLOBAL){sql+=" and team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and assignee_id=?";args.add(a.userId());}
        return jdbc.query(sql+(lock?" for update":""),(r,n)->new OpportunityReference(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),args.toArray()).stream().findFirst();
    }
}

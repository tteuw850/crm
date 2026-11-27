package com.atlantic.crm.campaign;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.campaign.CampaignModel.*;
import static com.atlantic.crm.campaign.CampaignErrors.*;

public final class JdbcCampaignRepository {
    private final JdbcTemplate jdbc;
    public JdbcCampaignRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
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
        return switch(a.scope()){case GLOBAL->"";case TEAM->{args.add(a.teamId());yield " and c.team_id=?";}
            case OWN->{args.add(a.teamId());args.add(a.userId());yield " and c.team_id=? and c.assignee_id=?";}};
    }
    private static View row(ResultSet r,int n)throws SQLException{
        return new View(r.getObject("id",UUID.class),new Data(r.getString("name"),r.getString("channel"),r.getString("status"),r.getObject("starts_on",java.time.LocalDate.class),r.getObject("ends_on",java.time.LocalDate.class)),
            r.getObject("assignee_id",UUID.class),r.getObject("team_id",UUID.class),r.getLong("version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    }
    View visible(Access a,UUID id,boolean lock){
        tx();List<Object> args=new ArrayList<>();args.add(id);
        var rows=jdbc.query("select c.* from campaigns c where c.id=?"+scope(a,args)+(lock?" for update of c":""),JdbcCampaignRepository::row,args.toArray());
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    List<View> list(Access a,Filter f,UUID after){
        tx();List<Object> args=new ArrayList<>();String sql="select c.* from campaigns c where true"+scope(a,args);
        if(f.q()!=null){sql+=" and strpos(lower(c.name),?)>0";args.add(f.q());}
        if(f.channel()!=null){sql+=" and c.channel=?";args.add(f.channel());}
        if(f.status()!=null){sql+=" and c.status=?";args.add(f.status());}
        if(f.activeOn()!=null){sql+=" and c.starts_on<=? and c.ends_on>=?";args.add(f.activeOn());args.add(f.activeOn());}
        if(after!=null){sql+=" and c.id>?";args.add(after);}args.add(f.limit()+1);
        return jdbc.query(sql+" order by c.id limit ?",JdbcCampaignRepository::row,args.toArray());
    }
    UUID insert(Access a,Create input,UUID owner,Instant now){
        tx();UUID id=UUID.randomUUID();Data d=input.data();
        jdbc.update("insert into campaigns(id,name,channel,status,starts_on,ends_on,assignee_id,team_id,version,created_at,updated_at) values(?,?,?,?,?,?,?,?,0,?,?)",
            id,d.name(),d.channel(),d.status(),d.startsOn(),d.endsOn(),owner,a.teamId(),Timestamp.from(now),Timestamp.from(now));return id;
    }
    private void update(View v,Instant now,String fields,Object...values){
        tx();List<Object> args=new ArrayList<>(Arrays.asList(values));args.add(Timestamp.from(now));args.add(v.id());args.add(v.version());
        if(jdbc.update("update campaigns set "+fields+",version=version+1,updated_at=? where id=? and version=?",args.toArray())!=1)throw conflict("VERSION_CONFLICT");
    }
    void patch(View v,Data d,Instant now){update(v,now,"name=?,channel=?,status=?,starts_on=?,ends_on=?",d.name(),d.channel(),d.status(),d.startsOn(),d.endsOn());}
    boolean leadVisible(Access a,View v,UUID lead,boolean lock){
        tx();if(lead==null)return false;
        List<Object> args=new ArrayList<>(List.of(lead,v.teamId(),v.assigneeId()));
        String sql="select l.id from leads l where l.id=? and l.team_id=? and l.assignee_id=?";
        if(a.scope()!=Scope.GLOBAL){sql+=" and l.team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){sql+=" and l.assignee_id=?";args.add(a.userId());}
        return jdbc.queryForList(sql+(lock?" for update of l":""),UUID.class,args.toArray()).size()==1;
    }
    void link(View v,UUID lead,String origin,UUID actor,Instant now){
        tx();jdbc.update("insert into campaign_leads(id,campaign_id,lead_id,origin,attributed_at,attributed_by) values(?,?,?,?,?,?)",
            UUID.randomUUID(),v.id(),lead,origin,Timestamp.from(now),actor);update(v,now,"name=name");
    }
    private String leadScope(Access a,View v,List<Object> args){
        args.add(v.id());args.add(v.teamId());args.add(v.assigneeId());
        String where=" where cl.campaign_id=? and l.team_id=? and l.assignee_id=?";
        if(a.scope()!=Scope.GLOBAL){where+=" and l.team_id=?";args.add(a.teamId());}
        if(a.scope()==Scope.OWN){where+=" and l.assignee_id=?";args.add(a.userId());}
        return where;
    }
    List<Attribution> leads(Access a,View v,UUID after,int limit){
        tx();List<Object> args=new ArrayList<>();
        String sql="select cl.* from campaign_leads cl join leads l on l.id=cl.lead_id"+leadScope(a,v,args);
        if(after!=null){sql+=" and cl.id>?";args.add(after);}args.add(limit+1);
        return jdbc.query(sql+" order by cl.id limit ?",(r,n)->new Attribution(r.getObject("id",UUID.class),r.getObject("lead_id",UUID.class),r.getString("origin"),r.getTimestamp("attributed_at").toInstant()),args.toArray());
    }
    Conversions conversions(Access a,View v){
        tx();List<Object> args=new ArrayList<>();
        String where=leadScope(a,v,args);
        String from=" from campaign_leads cl join leads l on l.id=cl.lead_id";
        return Objects.requireNonNull(jdbc.queryForObject("select count(distinct cl.id) as attributed, count(distinct o.id) as won"+from+
            " left join opportunities o on o.lead_id=l.id and o.team_id=l.team_id and o.assignee_id=l.assignee_id and o.outcome='WON'"+where,
            (r,n)->new Conversions(r.getLong("attributed"),r.getLong("won")),args.toArray()));
    }
}

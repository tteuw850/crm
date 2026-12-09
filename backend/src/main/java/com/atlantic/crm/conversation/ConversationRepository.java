package com.atlantic.crm.conversation;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.channel.ChannelAccess.Scope;
import com.atlantic.crm.identity.IdentityException;

public final class ConversationRepository {
    private final JdbcTemplate jdbc;
    public ConversationRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    private void requireTx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("Conversation transaction required");
    }
    private static Instant instant(ResultSet r,String field)throws SQLException{
        Timestamp t=r.getTimestamp(field);return t==null?null:t.toInstant();
    }
    private static Timestamp ts(Instant t){return t==null?null:Timestamp.from(t);}
    private static UUID id(ResultSet r,String field)throws SQLException{return r.getObject(field,UUID.class);}
    private static Conversation row(ResultSet r,int n)throws SQLException{
        return new Conversation(id(r,"id"),id(r,"channel_id"),id(r,"channel_identity_id"),id(r,"contact_id"),
            id(r,"lead_id"),id(r,"team_id"),id(r,"assignee_id"),State.valueOf(r.getString("state")),r.getLong("version"),
            id(r,"episode_id"),instant(r,"created_at"),instant(r,"updated_at"),instant(r,"last_activity_at"),
            instant(r,"waiting_since"),instant(r,"first_human_response_at"),instant(r,"closed_at"));
    }
    Optional<Conversation> get(UUID id,boolean lock){
        requireTx();return jdbc.query("select * from conversations where id=?"+(lock?" for update":""),ConversationRepository::row,id).stream().findFirst();
    }
    Optional<ChannelRef> channel(UUID id){
        requireTx();
        return jdbc.query("select id,kind,mode,owner_user_id from channels where id=?",
            (r,n)->new ChannelRef(id,r.getString("kind"),r.getString("mode"),r.getObject("owner_user_id",UUID.class),
                jdbc.queryForList("select team_id from channel_teams where channel_id=? order by team_id",UUID.class,id)),id).stream().findFirst();
    }
    Optional<IdentityRef> identity(UUID channel,UUID identity){
        requireTx();
        return jdbc.query("select id,channel_id,contact_id from channel_identities where channel_id=? and id=?",
            (r,n)->new IdentityRef(id(r,"id"),id(r,"channel_id"),id(r,"contact_id")),channel,identity).stream().findFirst();
    }
    Optional<ConversationService.CustomerSummary> customerSummary(UUID contact,UUID team){
        requireTx();
        return jdbc.query("""
            select c.id,c.name,c.city,c.uf,c.owner_user_id,c.team_id,u.name as owner_name,t.name as team_name
            from customers c join users u on u.id=c.owner_user_id join teams t on t.id=c.team_id
            where c.id=? and c.team_id=? and c.active and t.active for share of c
            """,(r,n)->new ConversationService.CustomerSummary(id(r,"id"),r.getString("name"),
                r.getString("city"),r.getString("uf"),id(r,"owner_user_id"),r.getString("owner_name"),
                id(r,"team_id"),r.getString("team_name")),contact,team).stream().findFirst();
    }
    record InboxLabels(String channel,String team,String assignee){}
    InboxLabels inboxLabels(Conversation c){
        requireTx();
        var rows=jdbc.query("""
            select ch.label,t.name,u.name as assignee_name
            from channels ch join teams t on t.id=? and t.active
            left join users u on u.id=?
            where ch.id=?
            """,(r,n)->new InboxLabels(r.getString("label"),r.getString("name"),r.getString("assignee_name")),
            c.teamId(),c.assigneeId(),c.channelId());
        if(rows.size()!=1||rows.getFirst().channel()==null||rows.getFirst().team()==null)
            throw new IllegalStateException("INBOX_LABEL_DEPENDENCY");
        return rows.getFirst();
    }
    Optional<ConversationService.RoutingSummary> routingSummary(Conversation c){
        requireTx();
        var rows=jdbc.query("""
            select rc.state,rc.expired,rc.next_check_at,ra.deadline,ra.seller_id,al.created_at as escalated_at
            from routing_cycles rc
            left join routing_attempts ra on ra.conversation_id=rc.conversation_id and ra.episode_id=rc.episode_id
                and ra.team_id=rc.team_id and ra.state='OFFERED'
            left join routing_alerts al on al.conversation_id=rc.conversation_id and al.episode_id=rc.episode_id and al.team_id=rc.team_id
            where rc.conversation_id=? and rc.episode_id=? and rc.team_id=?
            """,(r,n)->{
                var state=com.atlantic.crm.routing.RoutingLifecycle.CycleState.valueOf(r.getString("state"));
                int expired=r.getInt("expired");Instant deadline=instant(r,"deadline"),next=instant(r,"next_check_at"),escalated=instant(r,"escalated_at");
                if(expired<0||expired>3||(state==com.atlantic.crm.routing.RoutingLifecycle.CycleState.OFFERED)!= (deadline!=null)
                    ||deadline!=null&&(!deadline.equals(next)||!Objects.equals(c.assigneeId(),id(r,"seller_id")))
                    ||state==com.atlantic.crm.routing.RoutingLifecycle.CycleState.ESCALATED&&(expired!=3||escalated==null))
                    throw new IllegalStateException("ROUTING_PROJECTION_INTEGRITY");
                return new ConversationService.RoutingSummary(state,expired,deadline,next,escalated);
            },c.id(),c.episodeId(),c.teamId());
        if(rows.size()>1)throw new IllegalStateException("ROUTING_PROJECTION_INTEGRITY");
        return rows.stream().findFirst();
    }
    boolean contactExists(UUID contact,UUID team){
        requireTx();
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from customers where id=? and team_id=? and active)",Boolean.class,contact,team));
    }
    boolean activeExists(UUID channel,UUID identity){
        requireTx();
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from conversations where channel_id=? and channel_identity_id=? and state<>'CLOSED')",Boolean.class,channel,identity));
    }
    private static String marks(int n){return String.join(",",Collections.nCopies(n,"?"));}
    List<Conversation> scan(Scope scope,ConversationPolicy.ReadScope read,UUID actor,Filter f,Instant after,UUID boundary,int batch){
        requireTx();
        if(scope.teamIds().isEmpty()||read==ConversationPolicy.ReadScope.NONE)return List.of();
        List<Object> args=new ArrayList<>();
        String sql="select c.* from conversations c join channels ch on ch.id=c.channel_id where c.team_id in ("+marks(scope.teamIds().size())+")";
        args.addAll(scope.teamIds());
        sql+=" and exists(select 1 from channel_teams t where t.channel_id=c.channel_id and t.team_id=c.team_id)";
        sql+=" and not exists(select 1 from channel_teams t where t.channel_id=c.channel_id and t.team_id not in ("+marks(scope.teamIds().size())+"))";
        args.addAll(scope.teamIds());
        if(scope.has("channel.personal.access")&&!scope.personalReadOwners().isEmpty()){
            sql+=" and (ch.kind<>'WHATSAPP_PERSONAL' or ch.owner_user_id in ("+marks(scope.personalReadOwners().size())+"))";
            args.addAll(scope.personalReadOwners());
        }else sql+=" and ch.kind<>'WHATSAPP_PERSONAL'";
        if(read==ConversationPolicy.ReadScope.OWN){sql+=" and c.assignee_id=?";args.add(actor);}
        if(read==ConversationPolicy.ReadScope.ELIGIBLE_QUEUE){sql+=" and (c.assignee_id=? or (c.assignee_id is null and c.state in ('WAITING','ESCALATED')))";args.add(actor);}
        if(f.state()!=null){sql+=" and c.state=?";args.add(f.state().name());}
        if(f.channelId()!=null){sql+=" and c.channel_id=?";args.add(f.channelId());}
        if(f.teamId()!=null){sql+=" and c.team_id=?";args.add(f.teamId());}
        if(f.assigneeId()!=null){sql+=" and c.assignee_id=?";args.add(f.assigneeId());}
        if(f.waiting()!=null)sql+=f.waiting()?" and c.waiting_since is not null":" and c.waiting_since is null";
        if(after!=null){sql+=" and (c.updated_at,c.id)<(?,?)";args.add(ts(after));args.add(boundary);}
        args.add(batch);
        return jdbc.query(sql+" order by c.updated_at desc,c.id desc limit ?",ConversationRepository::row,args.toArray());
    }
    void insert(Conversation c){
        requireTx();
        jdbc.update("insert into conversations(id,channel_id,channel_identity_id,contact_id,lead_id,team_id,assignee_id,state,version,episode_id,created_at,updated_at,last_activity_at,waiting_since,first_human_response_at,closed_at) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            c.id(),c.channelId(),c.channelIdentityId(),c.contactId(),c.leadId(),c.teamId(),c.assigneeId(),c.state().name(),c.version(),c.episodeId(),
            ts(c.createdAt()),ts(c.updatedAt()),ts(c.lastActivityAt()),ts(c.waitingSince()),ts(c.firstHumanResponseAt()),ts(c.closedAt()));
        episode(c);
    }
    private void episode(Conversation c){
        jdbc.update("insert into conversation_episodes(id,conversation_id,opened_at) values (?,?,?)",c.episodeId(),c.id(),ts(c.updatedAt()));
    }
    void update(Conversation old,Conversation c){
        requireTx();
        if(jdbc.update("update conversations set team_id=?,assignee_id=?,state=?,version=?,episode_id=?,updated_at=?,last_activity_at=?,waiting_since=?,first_human_response_at=?,closed_at=? where id=? and version=?",
            c.teamId(),c.assigneeId(),c.state().name(),c.version(),c.episodeId(),ts(c.updatedAt()),ts(c.lastActivityAt()),ts(c.waitingSince()),
            ts(c.firstHumanResponseAt()),ts(c.closedAt()),c.id(),old.version())!=1)throw new IdentityException(409,"VERSION_CONFLICT");
        if(c.state()==State.CLOSED && jdbc.update("update conversation_episodes set closed_at=?,first_human_response_at=?,waiting_since=? where id=? and conversation_id=? and closed_at is null",
            ts(c.closedAt()),ts(c.firstHumanResponseAt()),ts(c.waitingSince()),c.episodeId(),c.id())!=1)throw new IllegalStateException("Episode mismatch");
        if(!c.episodeId().equals(old.episodeId()))episode(c);
    }
    void event(Conversation old,Conversation c,String type,UUID actor,UUID correlation){
        requireTx();
        jdbc.update("insert into conversation_events(id,conversation_id,episode_id,event_type,aggregate_version,channel_id,actor_id,correlation_id,occurred_at,previous_state,next_state) values (?,?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID(),c.id(),c.episodeId(),type,c.version(),c.channelId(),actor,correlation,ts(c.updatedAt()),
            old==null?null:old.state().name(),c.state().name());
    }
}

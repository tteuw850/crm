package com.atlantic.crm.message;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.channel.CommunicationAdapter.MessageType;
import static com.atlantic.crm.message.MessageModel.*;
public final class MessageRepository {
    private final JdbcTemplate jdbc;
    public MessageRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    void requireTx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("Message transaction required");
    }
    void lockIdentity(){
        requireTx();
        if(jdbc.queryForList("select id from roles where code='MASTER' and active=true for update",UUID.class).size()!=1)
            throw new IdentityException(503,"IDENTITY_DEPENDENCY_UNAVAILABLE");
    }
    static UUID id(ResultSet r,String k)throws SQLException{return r.getObject(k,UUID.class);}
    static Instant instant(ResultSet r,String k)throws SQLException{Timestamp t=r.getTimestamp(k);return t==null?null:t.toInstant();}
    static Timestamp ts(Instant t){return t==null?null:Timestamp.from(t);}
    Optional<Conversation> conversation(UUID id,boolean lock){
        requireTx();
        return jdbc.query("select * from conversations where id=?"+(lock?" for update":""),
            (r,n)->new Conversation(id(r,"id"),id(r,"channel_id"),id(r,"channel_identity_id"),id(r,"contact_id"),id(r,"lead_id"),
                id(r,"team_id"),id(r,"assignee_id"),State.valueOf(r.getString("state")),r.getLong("version"),id(r,"episode_id"),
                instant(r,"created_at"),instant(r,"updated_at"),instant(r,"last_activity_at"),instant(r,"waiting_since"),
                instant(r,"first_human_response_at"),instant(r,"closed_at")),id).stream().findFirst();
    }
    Optional<ChannelRef> channel(UUID id){
        requireTx();return jdbc.query("select id,kind,mode,owner_user_id from channels where id=?",
            (r,n)->new ChannelRef(id,r.getString("kind"),r.getString("mode"),id(r,"owner_user_id"),
                jdbc.queryForList("select team_id from channel_teams where channel_id=? order by team_id",UUID.class,id)),id).stream().findFirst();
    }
    boolean fakeSendAvailable(UUID channel){
        requireTx();return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from channels where id=? and mode='FAKE' and state='ENABLED')",Boolean.class,channel));
    }
    boolean identityMatches(Conversation c,String external){
        requireTx();return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from channel_identities where id=? and channel_id=? and external_identity_ref=?)",
            Boolean.class,c.channelIdentityId(),c.channelId(),external));
    }
    private static Stored row(ResultSet r,int n)throws SQLException{
        Message m=new Message(id(r,"id"),id(r,"conversation_id"),id(r,"episode_id"),r.getLong("sequence"),
            Direction.valueOf(r.getString("direction")),ActorType.valueOf(r.getString("actor_type")),id(r,"actor_id"),
            MessageType.valueOf(r.getString("type")),r.getString("text"),List.of(),Status.valueOf(r.getString("status")),
            instant(r,"occurred_at"),instant(r,"received_at"),instant(r,"created_at"),instant(r,"accepted_at"),
            instant(r,"delivery_updated_at"),r.getString("failure_code"));
        return new Stored(m,id(r,"channel_id"),r.getString("provider_message_id"),r.getString("command_hash"),r.getString("content_ref"));
    }
    Optional<Stored> find(UUID id,boolean lock){
        requireTx();return jdbc.query("select * from messages where id=?"+(lock?" for update":""),MessageRepository::row,id).stream().findFirst();
    }
    Optional<Stored> provider(UUID channel,String provider,Direction direction){
        requireTx();return jdbc.query("select * from messages where channel_id=? and provider_message_id=? and direction=?",
            MessageRepository::row,channel,provider,direction.name()).stream().findFirst();
    }
    Optional<UUID> source(UUID channel,String source){
        requireTx();return jdbc.queryForList("select message_id from message_inbound_keys where channel_id=? and source_event_id=?",UUID.class,channel,source).stream().findFirst();
    }
    void source(UUID channel,String source,UUID message){
        requireTx();jdbc.update("insert into message_inbound_keys(channel_id,source_event_id,message_id) values (?,?,?)",channel,source,message);
    }
    List<Stored> list(UUID conversation,long after,int limit){
        requireTx();return jdbc.query("select * from messages where conversation_id=? and sequence>? order by sequence asc limit ?",
            MessageRepository::row,conversation,after,limit);
    }
    long sequence(UUID conversation){
        requireTx();return Math.addExact(Objects.requireNonNull(jdbc.queryForObject("select coalesce(max(sequence),0) from messages where conversation_id=?",Long.class,conversation)),1);
    }
    void insert(Stored s){
        requireTx();Message m=s.message();
        jdbc.update("insert into messages(id,conversation_id,episode_id,channel_id,sequence,direction,actor_type,actor_id,type,text,content_ref,status,provider_message_id,command_hash,occurred_at,received_at,created_at,accepted_at,delivery_updated_at,failure_code) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            m.id(),m.conversationId(),m.episodeId(),s.channelId(),m.sequence(),m.direction().name(),m.actorType().name(),m.actorId(),
            m.type().name(),m.text(),s.contentRef(),m.status().name(),s.providerMessageId(),s.commandHash(),ts(m.occurredAt()),
            ts(m.receivedAt()),ts(m.createdAt()),ts(m.acceptedAt()),ts(m.deliveryUpdatedAt()),m.failureCode());
    }
    void update(Stored old,Stored next){
        requireTx();Message m=next.message();
        if(jdbc.update("update messages set status=?,provider_message_id=?,accepted_at=?,delivery_updated_at=?,failure_code=? where id=? and status=?",
            m.status().name(),next.providerMessageId(),ts(m.acceptedAt()),ts(m.deliveryUpdatedAt()),m.failureCode(),m.id(),old.message().status().name())!=1)
            throw new IdentityException(409,"MESSAGE_STATE_CONFLICT");
    }
    void event(Stored s,String event,Status previous,UUID correlation,Instant now){
        requireTx();Message m=s.message();
        jdbc.update("insert into message_events(id,message_id,conversation_id,channel_id,sequence,event_type,previous_status,next_status,correlation_id,recorded_at) values (?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID(),m.id(),m.conversationId(),s.channelId(),m.sequence(),event,previous==null?null:previous.name(),m.status().name(),correlation,ts(now));
    }
}

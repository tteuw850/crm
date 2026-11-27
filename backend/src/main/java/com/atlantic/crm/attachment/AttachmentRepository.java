package com.atlantic.crm.attachment;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.identity.IdentityException;
import static com.atlantic.crm.attachment.AttachmentModel.*;
public final class AttachmentRepository {
    private final JdbcTemplate jdbc;
    public AttachmentRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    void requireTx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("Attachment transaction required");
    }
    static UUID id(ResultSet r,String k)throws SQLException{return r.getObject(k,UUID.class);}
    static Instant time(ResultSet r,String k)throws SQLException{Timestamp t=r.getTimestamp(k);return t==null?null:t.toInstant();}
    Optional<Conversation> conversation(UUID id){
        requireTx();return jdbc.query("select * from conversations where id=? for update",(r,n)->new Conversation(
            id(r,"id"),id(r,"channel_id"),id(r,"channel_identity_id"),id(r,"contact_id"),id(r,"lead_id"),id(r,"team_id"),
            id(r,"assignee_id"),com.atlantic.crm.conversation.ConversationModel.State.valueOf(r.getString("state")),r.getLong("version"),id(r,"episode_id"),
            time(r,"created_at"),time(r,"updated_at"),time(r,"last_activity_at"),time(r,"waiting_since"),time(r,"first_human_response_at"),time(r,"closed_at")),id).stream().findFirst();
    }
    Optional<ChannelRef> channel(UUID id){
        requireTx();return jdbc.query("select id,kind,mode,owner_user_id from channels where id=?",(r,n)->new ChannelRef(
            id,r.getString("kind"),r.getString("mode"),id(r,"owner_user_id"),jdbc.queryForList("select team_id from channel_teams where channel_id=? order by team_id",UUID.class,id)),id).stream().findFirst();
    }
    private static Stored row(ResultSet r,int n)throws SQLException{
        var a=new Attachment(id(r,"id"),r.getString("mime_type"),r.getLong("size_bytes"),r.getString("file_name"),
            r.getString("sha256"),AttachmentModel.State.valueOf(r.getString("state")));
        return new Stored(a,id(r,"conversation_id"),id(r,"channel_id"),id(r,"message_id"),id(r,"creator_id"),time(r,"created_at"));
    }
    Optional<Stored> find(UUID c,UUID ch,UUID id){
        requireTx();return jdbc.query("select * from attachments where id=? and conversation_id=? and channel_id=? for update",AttachmentRepository::row,id,c,ch).stream().findFirst();
    }
    void insert(Stored s){
        requireTx();Attachment a=s.attachment();
        jdbc.update("insert into attachments(id,conversation_id,channel_id,message_id,creator_id,mime_type,size_bytes,file_name,sha256,state,created_at) values (?,?,?,?,?,?,?,?,?,?,?)",
            a.id(),s.conversationId(),s.channelId(),s.messageId(),s.creatorId(),a.mimeType(),a.sizeBytes(),a.fileName(),a.sha256(),a.state().name(),Timestamp.from(s.createdAt()));
    }
    void finish(UUID id,AttachmentModel.State state){
        requireTx();if(jdbc.update("update attachments set state=? where id=? and state='PENDING'",state.name(),id)!=1)
            throw new IdentityException(409,"ATTACHMENT_STATE_CONFLICT");
    }
    boolean messageMatches(Conversation c,UUID message,UUID actor){
        requireTx();return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from messages where id=? and conversation_id=? and channel_id=? and episode_id=? and direction='OUTBOUND' and actor_type='HUMAN' and actor_id=? and status='QUEUED')",
            Boolean.class,message,c.id(),c.channelId(),c.episodeId(),actor));
    }
    void link(Stored s,UUID message){
        requireTx();if(jdbc.update("update attachments set message_id=? where id=? and message_id is null and state='READY'",message,s.attachment().id())!=1)
            throw new IdentityException(409,"ATTACHMENT_LINK_CONFLICT");
    }
}

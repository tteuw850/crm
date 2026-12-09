package com.atlantic.crm.message;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.atlantic.crm.message.MessageRepository.*;

/** A210 candidate persistence. Caller owns the identity/conversation transaction. */
final class JdbcMessageOutbox {
    enum State { PENDING, PROCESSING, DONE, DEAD, UNKNOWN }
    record Row(UUID messageId,UUID eventId,UUID conversationId,UUID channelId,UUID teamId,
               long authzVersion,State state,int attempts,long version,Instant nextAt,
               UUID lease,Instant leaseUntil,String failure){}
    private final JdbcTemplate jdbc;
    private final MessageRepository messages;
    JdbcMessageOutbox(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);messages=new MessageRepository(jdbc);}
    private static Row row(java.sql.ResultSet r,int n)throws java.sql.SQLException{
        return new Row(id(r,"message_id"),id(r,"event_id"),id(r,"conversation_id"),id(r,"channel_id"),id(r,"team_id"),
            r.getLong("authz_version"),State.valueOf(r.getString("state")),r.getInt("attempts"),r.getLong("version"),
            instant(r,"next_at"),id(r,"lease_id"),instant(r,"lease_until"),r.getString("failure_code"));
    }
    void enqueue(MessageModel.Message m,UUID channel,UUID team,long authzVersion,Instant now){
        messages.requireTx();
        one(jdbc.update("""
            insert into message_outbox(message_id,event_id,conversation_id,channel_id,team_id,authz_version,state,attempts,version,next_at)
            values (?,?,?,?,?,?,'PENDING',0,0,?)
            """,m.id(),UUID.randomUUID(),m.conversationId(),channel,team,authzVersion,ts(now)));
    }
    Optional<Row> get(UUID message,boolean lock){
        messages.requireTx();return jdbc.query("select * from message_outbox where message_id=?"+(lock?" for update":""),
            JdbcMessageOutbox::row,message).stream().findFirst();
    }
    Optional<Row> due(Set<UUID> teams,Instant now,State state){
        messages.requireTx();if(teams.isEmpty())return Optional.empty();
        String column=state==State.PENDING?"next_at":state==State.PROCESSING?"lease_until":null;
        if(column==null)throw new IllegalArgumentException("Invalid due state");
        var args=new ArrayList<Object>();args.add(state.name());args.add(ts(now));args.addAll(teams.stream().sorted().toList());
        return jdbc.query("select * from message_outbox where state=? and "+column+"<=? and team_id in ("+
            String.join(",",Collections.nCopies(teams.size(),"?"))+") order by "+column+",message_id limit 1",
            JdbcMessageOutbox::row,args.toArray()).stream().findFirst();
    }
    Row update(Row old,State state,int attempts,Instant next,UUID lease,Instant until,String failure){
        messages.requireTx();one(jdbc.update("""
            update message_outbox set state=?,attempts=?,version=version+1,next_at=?,lease_id=?,lease_until=?,failure_code=?
            where message_id=? and version=? and state=? and lease_id is not distinct from ?
            """,state.name(),attempts,ts(next),lease,ts(until),failure,old.messageId(),old.version(),old.state().name(),old.lease()));
        return get(old.messageId(),false).orElseThrow();
    }
    void event(Row r,String actor,long grantVersion,String action,Instant at){
        messages.requireTx();one(jdbc.update("""
            insert into message_outbox_events(id,message_id,aggregate_version,team_id,actor_code,grant_version,action,state,attempts,failure_code,recorded_at)
            values (?,?,?,?,?,?,?,?,?,?,?)
            """,UUID.randomUUID(),r.messageId(),r.version(),r.teamId(),actor,grantVersion,action,r.state().name(),r.attempts(),r.failure(),ts(at)));
    }
    private static void one(int n){if(n!=1)throw new com.atlantic.crm.identity.IdentityException(409,"OUTBOX_CONFLICT");}
}

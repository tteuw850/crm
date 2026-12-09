package com.atlantic.crm.routing;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

/** PostgreSQL persistence candidate; schema is reserved separately from operational Flyway. */
public final class JdbcRoutingStore {
    private final JdbcTemplate jdbc;
    public JdbcRoutingStore(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    private void tx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("ROUTING_TRANSACTION_REQUIRED");
    }
    private static Timestamp ts(Instant t){return t==null?null:Timestamp.from(t);}
    private static Instant time(ResultSet r,String field)throws SQLException{
        var t=r.getTimestamp(field);return t==null?null:t.toInstant();
    }
    private static UUID id(ResultSet r,String field)throws SQLException{return r.getObject(field,UUID.class);}
    private static Key key(ResultSet r)throws SQLException{
        return new Key(id(r,"conversation_id"),id(r,"episode_id"),id(r,"team_id"));
    }
    private static Cycle cycle(ResultSet r,int n)throws SQLException{
        return new Cycle(key(r),CycleState.valueOf(r.getString("state")),r.getInt("expired"),
            time(r,"first_response_at"),time(r,"next_check_at"));
    }
    private static Attempt attempt(ResultSet r,int n)throws SQLException{
        return new Attempt(id(r,"id"),key(r),r.getInt("number"),id(r,"seller_id"),
            time(r,"assigned_at"),time(r,"deadline"),AttemptState.valueOf(r.getString("state")),time(r,"finished_at"));
    }
    private static void one(int n){if(n!=1)throw new IllegalStateException("ROUTING_CONCURRENT_CHANGE");}

    /** Invoked only under the shared identity/conversation locks in a manual accept transaction.
     * Accepting an offer does not stop or restart its human-response SLA. A direct
     * unoffered claim cancels a waiting automatic cycle without inventing an offer.
     * A manually accepted escalation retains the historical terminal alert. */
    public void reconcileManualClaim(com.atlantic.crm.conversation.ConversationModel.Conversation c,UUID actor,Instant now){
        tx();Objects.requireNonNull(c);Objects.requireNonNull(actor);Objects.requireNonNull(now);
        var key=new Key(c.id(),c.episodeId(),c.teamId());
        var found=lockCycle(key);
        if(found.isEmpty()){
            if(c.assigneeId()!=null||c.state()==com.atlantic.crm.conversation.ConversationModel.State.ESCALATED)
                throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
            return;
        }
        var cycle=found.get();
        if(!cycle.key().equals(key))throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
        var attempt=active(key);
        if((cycle.state()==CycleState.OFFERED)!=attempt.isPresent())
            throw new IllegalStateException("ROUTING_INVARIANT");
        if(attempt.isPresent()){
            var a=attempt.get();
            if(c.state()!=com.atlantic.crm.conversation.ConversationModel.State.WAITING||
                !actor.equals(c.assigneeId())||!actor.equals(a.sellerId())||
                a.number()!=cycle.expired()+1||!a.deadline().equals(cycle.nextCheck()))
                throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
            if(!now.isBefore(a.deadline()))
                throw new com.atlantic.crm.identity.IdentityException(409,"OFFER_EXPIRED");
            return;
        }
        if(c.assigneeId()!=null)throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
        switch(cycle.state()){
            case WAITING -> {
                if(c.state()!=com.atlantic.crm.conversation.ConversationModel.State.WAITING)
                    throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
                update(cycle,CycleState.CANCELLED,cycle.expired(),null,null);
            }
            case ESCALATED -> {
                if(c.state()!=com.atlantic.crm.conversation.ConversationModel.State.ESCALATED||cycle.expired()!=3)
                    throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
            }
            default -> throw new com.atlantic.crm.identity.IdentityException(409,"ROUTING_STATE_CONFLICT");
        }
    }
    /** Current episode's verified first human acceptance, called inside the conversation transaction.
     * Terminal cycles retain their historical state; never undo a committed expiry/escalation. */
    public void completeAcceptedResponse(com.atlantic.crm.conversation.ConversationModel.Conversation c,UUID author,Instant first,Instant now){
        tx();Objects.requireNonNull(author);Objects.requireNonNull(first);Objects.requireNonNull(now);
        if(first.isAfter(now))throw new IllegalStateException("ROUTING_RESPONSE_CONFLICT");
        var key=new Key(c.id(),c.episodeId(),c.teamId());
        var cycle=lockCycle(key).orElse(null);if(cycle==null)return;
        if(!cycle.key().equals(key))throw new IllegalStateException("ROUTING_RESPONSE_CONFLICT");
        var a=active(key);
        if((cycle.state()==CycleState.OFFERED)!=a.isPresent())throw new IllegalStateException("ROUTING_INVARIANT");
        if(cycle.state()==CycleState.ANSWERED||cycle.state()==CycleState.ESCALATED||cycle.state()==CycleState.CANCELLED)return;
        if(a.isPresent()){
            var attempt=a.get();
            finish(attempt,first.isBefore(attempt.assignedAt())||!author.equals(attempt.sellerId())?AttemptState.CANCELLED:AttemptState.ANSWERED,now);
        }
        update(cycle,CycleState.ANSWERED,cycle.expired(),first,null);
    }

    Optional<Cycle> lockCycle(Key k){
        tx();
        return jdbc.query("select * from routing_cycles where conversation_id=? and episode_id=? for update",
            JdbcRoutingStore::cycle,k.conversationId(),k.episodeId()).stream().findFirst();
    }
    void create(Key k,Instant next){
        tx();
        one(jdbc.update("insert into routing_cycles(conversation_id,episode_id,team_id,state,expired,next_check_at) values (?,?,?,'WAITING',0,?)",
            k.conversationId(),k.episodeId(),k.teamId(),ts(next)));
    }
    UUID lockCursor(UUID team){
        tx();
        jdbc.update("insert into routing_cursors(team_id) values (?) on conflict(team_id) do nothing",team);
        return jdbc.queryForObject("select last_seller_id from routing_cursors where team_id=? for update",UUID.class,team);
    }
    void advance(UUID team,UUID seller){
        tx();one(jdbc.update("update routing_cursors set last_seller_id=? where team_id=?",seller,team));
    }
    void update(Cycle c,CycleState state,int expired,Instant firstResponse,Instant next){
        tx();var k=c.key();
        one(jdbc.update("""
            update routing_cycles set state=?,expired=?,first_response_at=?,next_check_at=?
            where conversation_id=? and episode_id=? and team_id=? and state=? and expired=?
            """,state.name(),expired,ts(firstResponse),ts(next),k.conversationId(),k.episodeId(),k.teamId(),c.state().name(),c.expired()));
    }
    Optional<Attempt> active(Key k){
        tx();return jdbc.query("""
            select * from routing_attempts where conversation_id=? and episode_id=? and team_id=? and state='OFFERED' for update
            """,JdbcRoutingStore::attempt,k.conversationId(),k.episodeId(),k.teamId()).stream().findFirst();
    }
    Optional<UUID> lastExpiredSeller(Key k){
        tx();return jdbc.query("select seller_id from routing_attempts where conversation_id=? and episode_id=? and team_id=? and state='EXPIRED' order by number desc limit 1",
            (r,n)->r.getObject(1,UUID.class),k.conversationId(),k.episodeId(),k.teamId()).stream().findFirst();
    }
    void insert(Attempt a){
        tx();var k=a.key();
        one(jdbc.update("""
            insert into routing_attempts(id,conversation_id,episode_id,team_id,number,seller_id,assigned_at,deadline,state)
            values (?,?,?,?,?,?,?,?,'OFFERED')
            """,a.id(),k.conversationId(),k.episodeId(),k.teamId(),a.number(),a.sellerId(),ts(a.assignedAt()),ts(a.deadline())));
    }
    record AttemptClock(Instant checkpoint,long remainingMicros,BusinessCalendar calendar){}
    private String holidays(BusinessCalendar c){return String.join(",",c.holidays().stream().sorted().map(Object::toString).toList());}
    void initializeClock(Attempt a,BusinessCalendar c){
        tx();one(jdbc.update("insert into routing_attempt_clocks(attempt_id,checkpoint,remaining_micros,holidays) values (?,?,?,?)",
            a.id(),ts(a.assignedAt()),300000000L,holidays(c)));
    }
    AttemptClock clock(Attempt a){
        tx();return jdbc.queryForObject("select checkpoint,remaining_micros,holidays from routing_attempt_clocks where attempt_id=? for update",(r,n)->{
            String h=r.getString("holidays");var days=new HashSet<java.time.LocalDate>();
            if(!h.isEmpty())for(String s:h.split(","))days.add(java.time.LocalDate.parse(s));
            return new AttemptClock(time(r,"checkpoint"),r.getLong("remaining_micros"),new BusinessCalendar(days));
        },a.id());
    }
    void recalculate(Attempt a,Instant checkpoint,long remaining,BusinessCalendar revised,Instant deadline){
        tx();
        one(jdbc.update("update routing_attempt_clocks set checkpoint=?,remaining_micros=?,holidays=? where attempt_id=?",
            ts(checkpoint),remaining,holidays(revised),a.id()));
        one(jdbc.update("update routing_attempts set deadline=? where id=? and state='OFFERED' and deadline=?",
            ts(deadline),a.id(),ts(a.deadline())));
    }
    void finish(Attempt a,AttemptState state,Instant now){
        tx();one(jdbc.update("update routing_attempts set state=?,finished_at=? where id=? and state='OFFERED'",
            state.name(),ts(now),a.id()));
    }
    void alert(Key k,Instant now){
        tx();one(jdbc.update("insert into routing_alerts(conversation_id,episode_id,team_id,created_at) values (?,?,?,?)",
            k.conversationId(),k.episodeId(),k.teamId(),ts(now)));
    }
    List<Due> due(Instant now,int limit,Due after){return due(now,limit,after,null);}
    /** Technical caller must supply a nonempty explicit team grant; null is legacy isolated candidate only. */
    List<Due> due(Instant now,int limit,Due after,Set<UUID> teams){
        tx();if(teams!=null&&teams.isEmpty())return List.of();var args=new ArrayList<Object>();args.add(ts(now));
        String sql="select conversation_id,episode_id,team_id,next_check_at,state,expired from routing_cycles where state in ('WAITING','OFFERED') and next_check_at<=?";
        if(teams!=null){sql+=" and team_id in ("+String.join(",",Collections.nCopies(teams.size(),"?"))+")";args.addAll(teams.stream().sorted().toList());}
        if(after!=null){
            sql+=" and (next_check_at,conversation_id,episode_id,team_id)>(?,?,?,?)";
            args.add(ts(after.at()));args.add(after.key().conversationId());args.add(after.key().episodeId());args.add(after.key().teamId());
        }
        sql+=" order by next_check_at,conversation_id,episode_id,team_id limit ?";args.add(limit);
        return jdbc.query(sql,(r,n)->new Due(key(r),time(r,"next_check_at"),CycleState.valueOf(r.getString("state")),r.getInt("expired")),args.toArray());
    }
    List<Alert> alerts(AlertAccess access,int limit){
        tx();var args=new ArrayList<Object>();
        String sql="select conversation_id,episode_id,team_id,created_at from routing_alerts";
        if(!access.master()){
            if(access.supervisorTeams().isEmpty())return List.of();
            sql+=" where team_id in ("+String.join(",",Collections.nCopies(access.supervisorTeams().size(),"?"))+")";
            args.addAll(access.supervisorTeams());
        }
        sql+=" order by created_at desc,conversation_id,episode_id limit ?";args.add(limit);
        return jdbc.query(sql,(r,n)->new Alert(key(r),time(r,"created_at")),args.toArray());
    }
}


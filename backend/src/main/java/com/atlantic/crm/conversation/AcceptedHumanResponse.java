package com.atlantic.crm.conversation;

import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.message.FakeMessageOutbox;
import com.atlantic.crm.message.MessageModel.*;
import com.atlantic.crm.routing.JdbcRoutingStore;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.conversation.ConversationModel.*;

/** Local acceptance effect; verifies persisted evidence, not a caller timestamp or human session.
 * The original author is causal provenance in conversation_events, not a worker credential. */
public final class AcceptedHumanResponse implements FakeMessageOutbox.AcceptedEffect {
    private final JdbcTemplate jdbc;private final ConversationRepository repo;private final JdbcRoutingStore routing;
    private final Audit audit;private final Clock clock;
    public AcceptedHumanResponse(JdbcTemplate jdbc,Audit audit,Clock clock){
        this.jdbc=Objects.requireNonNull(jdbc);repo=new ConversationRepository(jdbc);routing=new JdbcRoutingStore(jdbc);
        this.audit=Objects.requireNonNull(audit);this.clock=Objects.requireNonNull(clock);
    }
    private record Proof(UUID actor,Instant accepted){}
    private static boolean success(Status s){return s==Status.SENT||s==Status.DELIVERED||s==Status.READ;}
    @Override public void apply(Conversation supplied,Message previous,Message current){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("ACCEPTANCE_TRANSACTION_REQUIRED");
        if(!previous.id().equals(current.id())||success(previous.status())||!success(current.status())||
            current.actorType()!=ActorType.HUMAN||current.direction()!=Direction.OUTBOUND)return;
        if(jdbc.queryForList("select id from roles where code='MASTER' and active for update",UUID.class).size()!=1)
            throw new IllegalStateException("IDENTITY_DEPENDENCY_UNAVAILABLE");
        var c=repo.get(supplied.id(),true).orElseThrow();
        if(!c.id().equals(current.conversationId())||!c.episodeId().equals(current.episodeId())||
            c.state()==State.CLOSED||c.closedAt()!=null||c.firstHumanResponseAt()!=null)return;
        Instant now=clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        // Require the specific update to have been persisted and to be genuine accepted evidence.
        boolean verified=Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from messages where id=? and conversation_id=? and episode_id=? and channel_id=?
                and actor_type='HUMAN' and direction='OUTBOUND' and actor_id=? and status in ('SENT','DELIVERED','READ')
                and provider_message_id is not null and accepted_at=? and accepted_at>=created_at)
            """,Boolean.class,current.id(),c.id(),c.episodeId(),c.channelId(),current.actorId(),Timestamp.from(current.acceptedAt())));
        if(!verified)throw new IllegalStateException("ACCEPTANCE_EVIDENCE_REQUIRED");
        var first=jdbc.query("""
            select m.actor_id,m.accepted_at from messages m join conversation_episodes e on e.id=m.episode_id and e.conversation_id=m.conversation_id
            where m.conversation_id=? and m.episode_id=? and m.channel_id=? and m.direction='OUTBOUND'
            and m.actor_type='HUMAN' and m.actor_id is not null and m.status in ('SENT','DELIVERED','READ')
            and m.provider_message_id is not null and m.accepted_at>=m.created_at and m.accepted_at>=e.opened_at and m.accepted_at<=?
            and exists(select 1 from messages i where i.conversation_id=m.conversation_id and i.episode_id=m.episode_id
                and i.channel_id=m.channel_id and i.direction='INBOUND' and i.sequence<m.sequence and i.received_at<=m.created_at)
            order by m.accepted_at,m.sequence limit 1
            """,(r,n)->new Proof(r.getObject(1,UUID.class),r.getTimestamp(2).toInstant()),
            c.id(),c.episodeId(),c.channelId(),Timestamp.from(now)).stream().findFirst().orElse(null);
        if(first==null)return;
        if(jdbc.update("""
            update conversation_episodes set first_human_response_at=? where id=? and conversation_id=?
            and closed_at is null and first_human_response_at is null
            """,Timestamp.from(first.accepted()),c.episodeId(),c.id())!=1)throw new IllegalStateException("ACCEPTANCE_EPISODE_CONFLICT");
        routing.completeAcceptedResponse(c,first.actor(),first.accepted(),now);
        var next=new Conversation(c.id(),c.channelId(),c.channelIdentityId(),c.contactId(),c.leadId(),c.teamId(),c.assigneeId(),
            c.state(),Math.addExact(c.version(),1),c.episodeId(),c.createdAt(),now,c.lastActivityAt(),c.waitingSince(),first.accepted(),null);
        UUID correlation=UUID.randomUUID();
        repo.update(c,next);repo.event(c,next,"routing.first_human_response",first.actor(),correlation);
        // No impersonation: automatic effect, original author remains causal provenance in the domain event.
        audit.success(new Event(null,"routing.first_human_response","CONVERSATION",c.id(),"SUCCESS",null,correlation,now,Map.of()));
    }
}

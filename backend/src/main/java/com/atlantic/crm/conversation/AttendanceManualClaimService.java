package com.atlantic.crm.conversation;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.routing.JdbcRoutingStore;
import com.atlantic.crm.shared.JdbcIdempotency;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.conversation.ConversationModel.*;

/** Internal approved manual accept. No controller, scheduler or provider. */
public final class AttendanceManualClaimService {
    private final JdbcTemplate jdbc;
    private final ConversationRepository repo;
    private final AttendanceReadAccess access;
    private final Sessions sessions;
    private final Audit audit;
    private final JdbcRoutingStore routing;
    private final Idempotency receipts;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate tx,independent;
    public AttendanceManualClaimService(JdbcTemplate jdbc,AttendanceReadAccess.PersonalGrants grants,
            Sessions sessions,Audit audit,Clock clock,ObjectMapper json,PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);repo=new ConversationRepository(jdbc);
        access=AttendanceReadAccess.approved(jdbc,grants);routing=new JdbcRoutingStore(jdbc);
        receipts=new JdbcIdempotency(jdbc);this.sessions=Objects.requireNonNull(sessions);
        this.audit=Objects.requireNonNull(audit);this.clock=Objects.requireNonNull(clock);this.json=Objects.requireNonNull(json);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private static final String ACTION="POST /conversations/{id}/claim";
    private void session(Principal p){
        if(p==null||p.userId()==null||!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
    }
    private Conversation authorize(Principal p,UUID id){
        session(p);
        var scope=access.lockAndResolve(p);
        if(!scope.has("conversation.claim"))throw fail(403,"FORBIDDEN");
        var c=repo.get(id,true).orElseThrow(()->fail(404,"NOT_FOUND"));
        var ch=repo.channel(c.channelId()).orElseThrow(()->fail(404,"NOT_FOUND"));
        if(!access.approved(p,"conversation.read",c)||!scope.teamIds().contains(c.teamId()))throw fail(404,"NOT_FOUND");
        if(!access.eligible(p,p.userId(),c.teamId(),ch))throw fail(403,"FORBIDDEN");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from user_roles ur join roles r on r.id=ur.role_id and r.active
            where ur.user_id=? and ur.revoked_at is null and (r.code='SUPERVISOR' or exists(
              select 1 from seller_profiles s where s.user_id=ur.user_id and s.active and
              ((r.code='SELLER_INTERNAL' and s.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and s.type='EXTERNAL')))))
            """,Boolean.class,p.userId())))throw fail(403,"FORBIDDEN");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("select state='ENABLED' from channels where id=?",Boolean.class,ch.id())))
            throw fail(409,"CHANNEL_UNAVAILABLE");
        session(p);return c;
    }
    private static String hash(long version){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("claim:"+version).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public Receipt claim(UUID id,long expectedVersion,String key){
        UUID correlation=UUID.randomUUID();var actor=new AtomicReference<Principal>();
        try{return Objects.requireNonNull(tx.execute(status->{
            Principal p=sessions.current();actor.set(p);session(p);
            if(id==null||expectedVersion<0)throw fail(400,"INVALID_INPUT");
            Conversation before=authorize(p,id);
            String canonical="/api/v1/conversations/"+id+"/claim";
            Instant now=clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            boolean[] applied={false};
            Receipt receipt=receipts.execute(new Key(p.userId(),"POST",canonical,ConversationInput.key(key)),hash(expectedVersion),now,()->{
                if(before.version()!=expectedVersion)throw fail(409,"VERSION_CONFLICT");
                if(before.state()!=State.WAITING&&before.state()!=State.ESCALATED)throw fail(409,"INVALID_TRANSITION");
                if(before.assigneeId()!=null&&!p.userId().equals(before.assigneeId()))throw fail(409,"CLAIM_CONFLICT");
                // Same identity -> conversation -> cycle lock order as automatic allocation.
                routing.reconcileManualClaim(before,p.userId(),now);
                var next=ConversationTransitions.apply(before,Action.CLAIM,p.userId(),new Change(expectedVersion,null,null,null),now);
                repo.update(before,next);
                repo.event(before,next,"conversation.claimed",p.userId(),correlation);
                if(!authorize(p,id).equals(next))throw fail(409,"CLAIM_CONFLICT");
                audit.success(new Event(p.userId(),ACTION,"CONVERSATION",id,"SUCCESS",null,correlation,now,Map.of()));
                applied[0]=true;
                return new Receipt(200,json.writeValueAsString(new ConversationService.Mutation(id,next.channelId(),next.teamId(),
                    next.assigneeId(),next.state(),next.version(),next.episodeId())));
            });
            if(receipt.status()!=200||receipt.json()==null)throw fail(503,"INVALID_CONVERSATION_RECEIPT");
            if(!applied[0]){
                var historical=json.readValue(receipt.json(),ConversationService.Mutation.class);
                var current=authorize(p,id);
                if(!id.equals(historical.id())||!current.channelId().equals(historical.channelId())||
                    !current.teamId().equals(historical.teamId())||!current.episodeId().equals(historical.episodeId())||
                    !p.userId().equals(historical.assigneeId())||!p.userId().equals(current.assigneeId())||
                    current.state()!=State.IN_PROGRESS||current.version()!=historical.version())
                    throw fail(409,"CLAIM_RECEIPT_STALE");
            }
            return receipt;
        }));}catch(RuntimeException ex){
            IdentityException safe=ex instanceof IdentityException i?i:fail(503,"CLAIM_DEPENDENCY_UNAVAILABLE");
            try{independent.executeWithoutResult(status->audit.deniedOrFailed(new Event(
                actor.get()==null?null:actor.get().userId(),ACTION,"CONVERSATION",null,
                Set.of(401,403,404,409).contains(safe.status())?"DENIED":"FAILURE",safe.code(),correlation,clock.instant(),Map.of())));}
            catch(RuntimeException failure){throw fail(503,"CONVERSATION_AUDIT_UNAVAILABLE");}
            throw safe;
        }
    }
}

package com.atlantic.crm.message;

import com.atlantic.crm.channel.*;
import com.atlantic.crm.channel.CommunicationAdapter.*;
import com.atlantic.crm.conversation.AttendanceReadAccess;
import com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.shared.JdbcIdempotency;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.message.MessageModel.*;

/** A210 independent FAKE-only composition. No controller, scheduler or default authority. */
public final class FakeMessageOutbox {
    public static final String WORKER="message-outbox-worker";
    public record WorkerGrant(String identity,long version,boolean active,Set<UUID> teams){
        public WorkerGrant{teams=Set.copyOf(teams);}
    }
    @FunctionalInterface public interface WorkerAuthority {Optional<WorkerGrant> current();}
    /** A trusted explicit commercial approval, not inferred from a role or persisted capability alone. */
    @FunctionalInterface public interface SendApproval {boolean allowed(Principal actor,Conversation c,ChannelRef channel);}
    /** Local, transactional accepted-message effect. Must not call providers. */
    @FunctionalInterface public interface AcceptedEffect {void apply(Conversation c,Message previous,Message current);}
    /** Explicit approved proposal/A206 composition; no default, no HTTP route. */
    public interface DocumentBinding {
        void verify(Principal origin,Conversation c,ChannelRef channel,ProposalDocumentRef ref,UUID linkedMessage);
        void link(Principal origin,Conversation c,ChannelRef channel,ProposalDocumentRef ref,UUID message,UUID correlation);
    }
    public record Queued(UUID messageId){}
    public record Result(UUID messageId,String state,int attempts,String failureCode){}
    private record Work(JdbcMessageOutbox.Row row,WorkerGrant grant,SendCommand command){}
    private final JdbcTemplate jdbc;
    private final MessageRepository repo;
    private final JdbcMessageOutbox outbox;
    private final AttendanceReadAccess access;
    private final Sessions sessions;
    private final Audit audit;
    private final SendApproval approval;
    private final WorkerAuthority authority;
    private final AcceptedEffect accepted;
    private final FakeCommunicationAdapter fake;
    private final DocumentBinding documents;
    private final JdbcIdempotency receipts;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate tx,independent;
    private static final Duration LEASE=Duration.ofSeconds(30);
    private static final String ACTION="POST /conversations/{id}/messages";
    public FakeMessageOutbox(JdbcTemplate jdbc,AttendanceReadAccess.PersonalGrants grants,Sessions sessions,
        Audit audit,SendApproval approval,WorkerAuthority authority,AcceptedEffect accepted,
        FakeCommunicationAdapter fake,Clock clock,ObjectMapper json,PlatformTransactionManager manager){
        this(jdbc,grants,sessions,audit,approval,authority,accepted,fake,clock,json,manager,null);
    }
    public FakeMessageOutbox(JdbcTemplate jdbc,AttendanceReadAccess.PersonalGrants grants,Sessions sessions,
        Audit audit,SendApproval approval,WorkerAuthority authority,AcceptedEffect accepted,
        FakeCommunicationAdapter fake,Clock clock,ObjectMapper json,PlatformTransactionManager manager,DocumentBinding documents){
        this.documents=documents;this.jdbc=Objects.requireNonNull(jdbc);repo=new MessageRepository(jdbc);outbox=new JdbcMessageOutbox(jdbc);
        access=AttendanceReadAccess.approved(jdbc,grants);this.sessions=Objects.requireNonNull(sessions);
        this.audit=Objects.requireNonNull(audit);this.approval=Objects.requireNonNull(approval);
        this.authority=Objects.requireNonNull(authority);this.accepted=Objects.requireNonNull(accepted);
        this.fake=Objects.requireNonNull(fake);this.clock=Objects.requireNonNull(clock);this.json=Objects.requireNonNull(json);
        receipts=new JdbcIdempotency(jdbc);tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private Instant now(){return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);}
    private static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private static IdentityException forbidden(){return fail(403,"FORBIDDEN");}
    private void outside(){if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("OUTBOX_EXTERNAL_TRANSACTION");}
    private WorkerGrant worker(){
        var g=Objects.requireNonNull(authority.current()).orElse(null);
        if(g==null||!WORKER.equals(g.identity())||!g.active()||g.version()<0||g.teams().isEmpty())throw forbidden();
        return g;
    }
    private void same(WorkerGrant g){if(!g.equals(worker()))throw forbidden();}
    private Conversation lockConversation(UUID id){repo.lockIdentity();return repo.conversation(id,true).orElseThrow(()->fail(404,"NOT_FOUND"));}
    private ChannelRef channel(Conversation c){return repo.channel(c.channelId()).orElseThrow(()->fail(404,"NOT_FOUND"));}
    private void authorize(Principal p,Conversation c,ChannelRef ch,UUID episode){
        if(p==null||p.userId()==null)throw fail(401,"SESSION_REQUIRED");
        if(!p.userId().equals(c.assigneeId())||!c.episodeId().equals(episode)||c.state()!=State.IN_PROGRESS||
            !"FAKE".equals(ch.mode())||!ch.teams().equals(List.of(c.teamId()))||
            "WHATSAPP_PERSONAL".equals(ch.kind())&&!p.userId().equals(ch.owner()))throw forbidden();
        var scope=access.lockAndResolve(p);
        if(!scope.has("message.send")||!scope.teamIds().contains(c.teamId())||!access.approved(p,"conversation.read",c)||!access.readContent(p,c))throw forbidden();
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from user_roles ur join roles r on r.id=ur.role_id and r.active
            join role_permissions rp on rp.role_id=r.id and rp.revoked_at is null
            join permissions p on p.id=rp.permission_id
            where ur.user_id=? and ur.revoked_at is null and p.code='message.send'
              and r.code in ('SUPERVISOR','SELLER_INTERNAL','SELLER_EXTERNAL'))
            """,Boolean.class,p.userId()))||!approval.allowed(p,c,ch))throw forbidden();
    }
    private MessageStore store(Principal origin,WorkerGrant g,UUID target){
        return new MessageStore(repo,audit,new MessageStore.Effects(){
            public void inbound(Conversation c,Message m){throw forbidden();}
            public void queued(Conversation c,Message m){
                if(origin==null)throw forbidden();
                outbox.enqueue(m,c.channelId(),c.teamId(),origin.authzVersion(),now());
                outbox.event(outbox.get(m.id(),true).orElseThrow(),"human-queue",origin.authzVersion(),"QUEUED",now());
            }
            public void delivery(Conversation c,Message old,Message current){
                if(g==null||!g.teams().contains(c.teamId()))throw forbidden();
                if(!MessageStates.success(old.status())&&MessageStates.success(current.status()))accepted.apply(c,old,current);
            }
        },new MessageWritePolicy(){
            public boolean inbound(Conversation c,ChannelRef ch,Inbound input){return false;}
            public boolean outbound(Conversation c,ChannelRef ch,Outbound cmd){
                if(origin==null||!origin.userId().equals(cmd.actorId())||cmd.actorType()!=ActorType.HUMAN)return false;
                authorize(origin,c,ch,cmd.episodeId());return origin.equals(sessions.current());
            }
            public boolean delivery(Conversation c,ChannelRef ch,Message m,DeliveryUpdate u){
                if(g==null||!g.teams().contains(c.teamId())||!m.id().equals(target))return false;
                same(g);return true;
            }
        },clock,json);
    }
    private String hash(Object o){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(o).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public Receipt enqueue(UUID conversation,UUID episode,String text,String key){return queue(conversation,episode,text,key,null);}
    public Receipt enqueueProposalDocument(UUID conversation,UUID episode,ProposalDocumentRef ref,String key){
        if(ref==null)throw fail(400,"INVALID_PROPOSAL_DOCUMENT");
        return queue(conversation,episode,null,key,ref);
    }
    private Receipt queue(UUID conversation,UUID episode,String text,String key,ProposalDocumentRef document){
        outside();UUID correlation=UUID.randomUUID();var actor=new java.util.concurrent.atomic.AtomicReference<Principal>();
        try{return Objects.requireNonNull(tx.execute(t->{
            Principal p=sessions.current();actor.set(p);
            return queueLocked(p,conversation,episode,text,key,document,correlation);
        }));}catch(RuntimeException ex){
            var safe=ex instanceof IdentityException e?e:fail(503,"OUTBOX_DEPENDENCY_UNAVAILABLE");
            try{independent.executeWithoutResult(t->audit.deniedOrFailed(new Event(actor.get()==null?null:actor.get().userId(),
                ACTION,"MESSAGE",null,safe.status()<500?"DENIED":"FAILURE",safe.code(),correlation,now(),Map.of())));}
            catch(RuntimeException e){throw fail(503,"MESSAGE_AUDIT_UNAVAILABLE");}
            throw safe;
        }
    }
    /** Caller owns transaction, idempotency and rollback audit. Reuses the exact queue path. */
    public Receipt enqueueProposalDocumentInTransaction(UUID conversation,UUID episode,ProposalDocumentRef ref,String key,UUID correlation){
        repo.requireTx();if(ref==null||correlation==null)throw fail(400,"INVALID_PROPOSAL_DOCUMENT");
        return queueLocked(sessions.current(),conversation,episode,null,key,ref,correlation);
    }
    /** Eligibility uses actual session, current accepted assignment and persisted grants. */
    public Conversation authorizeProposalConversation(UUID conversation,UUID episode){
        repo.requireTx();Principal p=sessions.current();var c=lockConversation(conversation);authorize(p,c,channel(c),episode);
        if(!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");return c;
    }
    public void authorizeProposalHistory(UUID conversation){
        repo.requireTx();Principal p=sessions.current();if(p==null)throw fail(401,"SESSION_REQUIRED");
        var c=lockConversation(conversation);var ch=channel(c);var scope=access.lockAndResolve(p);
        if(!"FAKE".equals(ch.mode())||!scope.has("message.read")||!scope.has("attachment.read")||!access.approved(p,"conversation.read",c)||!access.readContent(p,c))throw forbidden();
        if(!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
    }
    private Receipt queueLocked(Principal p,UUID conversation,UUID episode,String text,String key,ProposalDocumentRef document,UUID correlation){
            if(p==null||p.userId()==null)throw fail(401,"SESSION_REQUIRED");
            if(conversation==null||episode==null||(document==null&&(text==null||text.isBlank()||text.length()>4096||text.indexOf(0)>=0)))throw fail(400,"INVALID_MESSAGE");
            if(document!=null&&documents==null)throw fail(403,"DOCUMENT_POLICY_PENDING");
            var c=lockConversation(conversation);var ch=channel(c);authorize(p,c,ch,episode);
            if(!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
            if(document!=null)documents.verify(p,c,ch,document,null);
            var result=receipts.execute(new Key(p.userId(),"POST","/api/v1/conversations/"+conversation+"/messages",key),
                hash(document==null?List.of(episode.toString(),text):List.of(episode.toString(),"DOCUMENT",document.canonical())),now(),()->{
                    UUID id=UUID.randomUUID();
                    var writer=store(p,null,null);
                    if(document==null)writer.appendOutbound(new Outbound(id,conversation,episode,ActorType.HUMAN,p.userId(),MessageType.TEXT,text),correlation);
                    else{writer.appendDocument(new Outbound(id,conversation,episode,ActorType.HUMAN,p.userId(),MessageType.DOCUMENT,null),correlation,document);
                        documents.link(p,c,ch,document,id,correlation);}
                    return new Receipt(202,json.writeValueAsString(new Queued(id)));
                });
            if(result.status()!=202||result.json()==null)throw fail(503,"INVALID_MESSAGE_RECEIPT");
            var q=json.readValue(result.json(),Queued.class);var m=repo.find(q.messageId(),true).orElseThrow();
            var row=outbox.get(q.messageId(),true).orElseThrow();
            if(!m.message().conversationId().equals(c.id())||!m.message().episodeId().equals(episode)||
                !p.userId().equals(m.message().actorId())||row.authzVersion()!=p.authzVersion())throw forbidden();
            if(document==null){if(m.message().type()!=MessageType.TEXT)throw fail(409,"DOCUMENT_REFERENCE_CONFLICT");}
            else{if(m.message().type()!=MessageType.DOCUMENT||!document.canonical().equals(m.contentRef()))throw fail(409,"DOCUMENT_REFERENCE_CONFLICT");documents.verify(p,c,ch,document,q.messageId());}
            authorize(p,c,ch,episode);if(!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
            return result;
    }
    private record Locked(Conversation conversation,ChannelRef channel,Stored stored,JdbcMessageOutbox.Row row){}
    private Locked locked(JdbcMessageOutbox.Row hint,WorkerGrant grant){
        if(!grant.teams().contains(hint.teamId()))throw forbidden();
        var c=lockConversation(hint.conversationId());var ch=channel(c);
        var m=repo.find(hint.messageId(),true).orElseThrow();
        var r=outbox.get(hint.messageId(),true).orElseThrow();
        if(!r.equals(hint)||!c.channelId().equals(r.channelId())||!c.teamId().equals(r.teamId())||
            !m.channelId().equals(r.channelId())||!m.message().conversationId().equals(c.id())||!grant.teams().contains(c.teamId())||
            !"FAKE".equals(ch.mode()))throw fail(409,"OUTBOX_CONFLICT");
        return new Locked(c,ch,m,r);
    }
    private Principal origin(Locked l){return new Principal(l.stored().message().actorId(),l.row().authzVersion());}
    private boolean authorized(Locked l){
        try{authorize(origin(l),l.conversation(),l.channel(),l.stored().message().episodeId());
            if(l.stored().message().type()==MessageType.DOCUMENT){if(documents==null)throw forbidden();documents.verify(origin(l),l.conversation(),l.channel(),ProposalDocumentRef.parse(l.stored().contentRef()),l.row().messageId());}
            else if(l.stored().message().type()!=MessageType.TEXT)throw forbidden();return true;}
        catch(IdentityException e){if(e.status()==401||e.status()==403||e.status()==404||(e.status()==409&&l.stored().message().type()==MessageType.DOCUMENT))return false;throw e;}
    }
    private Message delivery(Locked l,WorkerGrant g,Status status,Accepted evidence,String failure){
        Instant at=now();
        return store(null,g,l.row().messageId()).updateDelivery(l.conversation().id(),l.row().messageId(),
            new DeliveryUpdate(status,evidence==null?null:evidence.providerMessageId(),evidence==null?null:evidence.acceptedAt(),at,failure),UUID.randomUUID());
    }
    private JdbcMessageOutbox.Row update(Locked l,WorkerGrant g,JdbcMessageOutbox.State state,int attempts,Instant next,UUID lease,Instant until,String failure,String event){
        var row=outbox.update(l.row(),state,attempts,next,lease,until,failure);
        outbox.event(row,WORKER,g.version(),event,now());same(g);return row;
    }
    private static Result result(JdbcMessageOutbox.Row r){return new Result(r.messageId(),r.state().name(),r.attempts(),r.failure());}
    private static String token(UUID message){return message.toString();}
    private record Claim(Work work,Result result){}
    private Claim claim(){
        repo.lockIdentity();var g=worker();var time=now();
        var hint=outbox.due(g.teams(),time,JdbcMessageOutbox.State.PENDING).orElse(null);
        if(hint==null)return new Claim(null,null);
        var l=locked(hint,g);
        if(!authorized(l)){
            delivery(l,g,Status.FAILED_FINAL,null,"AUTHORIZATION_REVOKED");
            return new Claim(null,result(update(l,g,JdbcMessageOutbox.State.DEAD,hint.attempts(),null,null,null,"AUTHORIZATION_REVOKED","DENIED")));
        }
        if(!repo.fakeSendAvailable(hint.channelId())){
            return new Claim(null,result(update(l,g,JdbcMessageOutbox.State.PENDING,hint.attempts(),time.plusSeconds(60),null,null,"CHANNEL_UNAVAILABLE","DEFERRED")));
        }
        if(hint.attempts()>=5)throw new IllegalStateException("OUTBOX_ATTEMPT_LIMIT");
        if(l.stored().message().status()==Status.FAILED_RETRYABLE)delivery(l,g,Status.QUEUED,null,null);
        delivery(l,g,Status.SENDING,null,null);
        var r=update(l,g,JdbcMessageOutbox.State.PROCESSING,hint.attempts()+1,null,UUID.randomUUID(),time.plus(LEASE),null,"LEASED");
        var m=l.stored().message();
        return new Claim(new Work(r,g,new SendCommand(m.id(),r.channelId(),l.conversation().channelIdentityId(),m.type(),
            m.type()==MessageType.DOCUMENT?l.stored().contentRef():"message:"+m.id(),token(m.id()),UUID.randomUUID())),null);
    }
    /** Single synchronous FAKE attempt, with no network or database transaction around adapter call. */
    public Optional<Result> processNext(){
        outside();var claim=Objects.requireNonNull(tx.execute(t->claim()));
        if(claim.work()==null)return Optional.ofNullable(claim.result());
        Work original=claim.work();
        // Renew the same lease with a fencing version immediately before transport.
        // Renewal never resurrects expired leases; recovery must mark them UNKNOWN.
        Claim preflight=Objects.requireNonNull(tx.execute(t->{
            Work w=original;
            repo.lockIdentity();same(w.grant());var l=locked(w.row(),w.grant());
            if(!now().isBefore(w.row().leaseUntil()))throw fail(409,"OUTBOX_LEASE_EXPIRED");
            if(!authorized(l)||!repo.fakeSendAvailable(w.row().channelId())){
                String code=authorized(l)?"CHANNEL_UNAVAILABLE":"AUTHORIZATION_REVOKED";
                delivery(l,w.grant(),Status.FAILED_FINAL,null,code);
                return new Claim(null,result(update(l,w.grant(),JdbcMessageOutbox.State.DEAD,w.row().attempts(),null,null,null,code,"DENIED_BEFORE_DISPATCH")));
            }
            var renewed=update(l,w.grant(),JdbcMessageOutbox.State.PROCESSING,w.row().attempts(),null,w.row().lease(),now().plus(LEASE),null,"LEASE_RENEWED");
            return new Claim(new Work(renewed,w.grant(),w.command()),null);
        }));
        if(preflight.work()==null)return Optional.of(preflight.result());
        Work w=preflight.work();
        SendResult response;
        try{response=fake.send(w.command());}catch(RuntimeException e){response=new Unknown("ADAPTER_FAILURE");}
        final SendResult outcome=response;
        return Optional.of(Objects.requireNonNull(tx.execute(t->finish(w,outcome))));
    }
    private Result finish(Work w,SendResult response){
        repo.lockIdentity();same(w.grant());var l=locked(w.row(),w.grant());
        if(!now().isBefore(w.row().leaseUntil()))throw fail(409,"OUTBOX_LEASE_EXPIRED");
        var r=w.row();var g=w.grant();
        if(response instanceof Accepted a){
            delivery(l,g,Status.SENT,a,null);
            return result(update(l,g,JdbcMessageOutbox.State.DONE,r.attempts(),null,null,null,null,"ACCEPTED"));
        }
        if(response instanceof Rejected reject){
            boolean retry=reject.retryable()&&r.attempts()<5;
            String code=retry?"PROVIDER_RETRYABLE":reject.retryable()?"RETRY_LIMIT":"PROVIDER_REJECTED";
            delivery(l,g,retry?Status.FAILED_RETRYABLE:Status.FAILED_FINAL,null,code);
            // Stable bounded jitter; only confirmed rejection permits another attempt.
            long delay=Math.min(60,(1L<<(r.attempts()-1))+Math.floorMod(r.messageId().hashCode(),3));
            return result(update(l,g,retry?JdbcMessageOutbox.State.PENDING:JdbcMessageOutbox.State.DEAD,r.attempts(),
                retry?now().plusSeconds(delay):null,null,null,code,retry?"RETRY_SCHEDULED":"FAILED_FINAL"));
        }
        delivery(l,g,Status.UNKNOWN,null,"AMBIGUOUS_RESULT");
        return result(update(l,g,JdbcMessageOutbox.State.UNKNOWN,r.attempts(),null,null,null,"AMBIGUOUS_RESULT","UNKNOWN"));
    }
    /** Expired leases are ambiguous, never reclaimed for another send. */
    public Optional<Result> recoverExpired(){
        outside();return tx.execute(t->{
            repo.lockIdentity();var g=worker();var hint=outbox.due(g.teams(),now(),JdbcMessageOutbox.State.PROCESSING).orElse(null);
            if(hint==null)return Optional.empty();
            var l=locked(hint,g);delivery(l,g,Status.UNKNOWN,null,"LEASE_EXPIRED");
            return Optional.of(result(update(l,g,JdbcMessageOutbox.State.UNKNOWN,hint.attempts(),null,null,null,"LEASE_EXPIRED","RECOVERED_UNKNOWN")));
        });
    }
    /** Lookup only, never resend on NOT_FOUND or unsupported evidence. */
    public Optional<Result> reconcile(UUID message){
        outside();var work=tx.execute(t->{
            repo.lockIdentity();var g=worker();var r=outbox.get(message,false).orElseThrow(()->fail(404,"NOT_FOUND"));
            if(!g.teams().contains(r.teamId()))throw forbidden();
            if(r.state()!=JdbcMessageOutbox.State.UNKNOWN)return null;
            locked(r,g);same(g);return new Work(r,g,null);
        });
        if(work==null)return Optional.empty();
        var proof=fake.queryDelivery(new ProviderRef(work.row().channelId(),null,token(message)));
        if(!(proof instanceof Found found))return Optional.empty();
        return Optional.of(Objects.requireNonNull(tx.execute(t->{
            repo.lockIdentity();same(work.grant());var l=locked(work.row(),work.grant());
            delivery(l,work.grant(),Status.SENT,found.acceptance(),null);
            return result(update(l,work.grant(),JdbcMessageOutbox.State.DONE,l.row().attempts(),null,null,null,null,"RECONCILED"));
        })));
    }
}

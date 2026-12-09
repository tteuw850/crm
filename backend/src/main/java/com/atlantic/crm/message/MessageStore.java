package com.atlantic.crm.message;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.channel.CommunicationAdapter.Inbound;
import com.atlantic.crm.channel.CommunicationAdapter.MessageType;
import com.atlantic.crm.conversation.ConversationModel.*;
import java.time.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.message.MessageModel.*;

/** Transactional primitive for trusted A209/A210 composition, not public ingress or sender.
 * Caller authorizes and performs lifecycle/outbox effects in the SAME transaction. */
public final class MessageStore {
    public interface Effects {
        void inbound(Conversation conversation,Message message);
        void queued(Conversation conversation,Message message);
        void delivery(Conversation conversation,Message previous,Message current);
    }
    private final MessageRepository repo;
    private final Audit audit;
    private final Effects effects;
    private final MessageWritePolicy policy;
    private final Clock clock;
    private final ObjectMapper json;
    public MessageStore(MessageRepository repo,Audit audit,Effects effects,MessageWritePolicy policy,Clock clock,ObjectMapper json){
        this.repo=Objects.requireNonNull(repo);this.audit=Objects.requireNonNull(audit);this.effects=Objects.requireNonNull(effects);
        this.policy=Objects.requireNonNull(policy);this.clock=Objects.requireNonNull(clock);this.json=Objects.requireNonNull(json);
    }
    static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private static IdentityException missing(){return fail(404,"NOT_FOUND");}
    private static IdentityException bad(){return fail(400,"INVALID_MESSAGE");}
    private static IdentityException collision(){return fail(409,"MESSAGE_IDENTITY_CONFLICT");}
    private static void token(String s){if(s==null||s.isBlank()||s.length()>512||s.chars().anyMatch(Character::isISOControl))throw bad();}
    private static void content(MessageType type,String text,String ref,boolean inbound){
        if(type==null||text!=null&&(text.length()>4096||text.indexOf(0)>=0))throw bad();
        if(type==MessageType.TEXT&&(text==null||text.isBlank()||ref!=null))throw bad();
        if(ref!=null)token(ref);
        if(!inbound&&type!=MessageType.TEXT)throw fail(409,"CONTENT_POLICY_PENDING");
        if(inbound&&type!=MessageType.TEXT&&type!=MessageType.UNSUPPORTED&&ref==null)throw bad();
    }
    private String hash(Object value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private Conversation locked(UUID id){
        if(id==null)throw bad();repo.lockIdentity();
        return repo.conversation(id,true).orElseThrow(MessageStore::missing);
    }
    private ChannelRef fake(Conversation c){
        ChannelRef ch=repo.channel(c.channelId()).orElseThrow(MessageStore::missing);
        if(!"FAKE".equals(ch.mode())||!ch.teams().contains(c.teamId()))throw fail(409,"CHANNEL_POLICY_PENDING");
        return ch;
    }
    private void open(Conversation c,UUID episode){
        if(c.state()==State.CLOSED||!c.episodeId().equals(episode))throw fail(409,"CONVERSATION_EPISODE_CONFLICT");
    }
    private void requireCurrentHuman(Conversation c,ChannelRef ch,UUID actor,UUID episode){
        if(actor==null||!actor.equals(c.assigneeId())||
            "WHATSAPP_PERSONAL".equals(ch.kind())&&!actor.equals(ch.owner()))throw fail(403,"FORBIDDEN");
        open(c,episode);
        if(c.state()!=State.IN_PROGRESS)throw fail(409,"CONVERSATION_STATE_CONFLICT");
    }
    private void success(Stored s,String event,Status previous,UUID actor,UUID correlation,Instant now){
        if(correlation==null)throw bad();
        repo.event(s,event,previous,correlation,now);
        audit.success(new Event(actor,event,"MESSAGE",s.message().id(),"SUCCESS",null,correlation,now,Map.of()));
    }
    private record InboundHash(UUID channelId,String providerId,String externalRef,Instant occurredAt,MessageType type,String text,String contentRef){}
    /** Caller resolves verified ingress and episode; duplicate cannot reopen conversation. */
    public AppendResult appendInbound(UUID conversationId,UUID episodeId,Inbound in,UUID correlation){
        if(in==null||in.channelId()==null||in.occurredAt()==null||correlation==null)throw bad();
        token(in.providerMessageId());token(in.externalIdentityRef());if(in.sourceEventId()!=null)token(in.sourceEventId());
        content(in.type(),in.text(),in.contentRef(),true);
        Conversation c=locked(conversationId);ChannelRef ch=fake(c);
        if(!c.channelId().equals(in.channelId())||!repo.identityMatches(c,in.externalIdentityRef()))throw missing();
        if(!policy.inbound(c,ch,in))throw fail(403,"FORBIDDEN");
        String hash=hash(new InboundHash(in.channelId(),in.providerMessageId(),in.externalIdentityRef(),in.occurredAt(),in.type(),in.text(),in.contentRef()));
        var old=repo.provider(c.channelId(),in.providerMessageId(),Direction.INBOUND);
        Optional<UUID> source=in.sourceEventId()==null?Optional.empty():repo.source(c.channelId(),in.sourceEventId());
        if(source.isPresent()&&(old.isEmpty()||!old.get().message().id().equals(source.get())))throw collision();
        if(old.isPresent()){
            Stored found=old.get();
            if(!found.message().conversationId().equals(c.id())||!found.commandHash().equals(hash))throw collision();
            if(in.sourceEventId()!=null&&source.isEmpty())repo.source(c.channelId(),in.sourceEventId(),found.message().id());
            return new AppendResult(found.message(),true);
        }
        open(c,episodeId);Instant now=clock.instant();
        Message m=new Message(UUID.randomUUID(),c.id(),c.episodeId(),repo.sequence(c.id()),Direction.INBOUND,ActorType.CONTACT,
            c.contactId(),in.type(),in.text(),List.of(),Status.RECEIVED,in.occurredAt(),now,now,null,null,null);
        Stored stored=new Stored(m,c.channelId(),in.providerMessageId(),hash,in.contentRef());repo.insert(stored);
        if(in.sourceEventId()!=null)repo.source(c.channelId(),in.sourceEventId(),m.id());
        effects.inbound(c,m);success(stored,"message.received",null,null,correlation,now);
        return new AppendResult(m,false);
    }
    /** Caller A210 must derive actor, reauthorize before replay and atomically persist outbox in Effects. */
    public AppendResult appendOutbound(Outbound command,UUID correlation){return append(command,correlation,null);}
    /** Internal A210 document candidate; caller must authorize and link the exact READY attachment in this transaction. */
    AppendResult appendDocument(Outbound command,UUID correlation,ProposalDocumentRef ref){
        if(ref==null||command==null||command.type()!=MessageType.DOCUMENT||command.actorType()!=ActorType.HUMAN||command.text()!=null)throw bad();
        return append(command,correlation,ref);
    }
    private AppendResult append(Outbound command,UUID correlation,ProposalDocumentRef ref){
        if(command==null||command.id()==null||command.episodeId()==null||command.actorType()==null||
            command.actorType()==ActorType.CONTACT||correlation==null||
            command.actorType()==ActorType.HUMAN&&command.actorId()==null)throw bad();
        if(ref==null)content(command.type(),command.text(),null,false);else token(ref.canonical());
        Conversation c=locked(command.conversationId());ChannelRef ch=fake(c);
        // Conservative human queue rule: assigned seller only; broader grants need review.
        if(command.actorType()==ActorType.HUMAN&&(!command.actorId().equals(c.assigneeId())||
            "WHATSAPP_PERSONAL".equals(ch.kind())&&!command.actorId().equals(ch.owner())))throw fail(403,"FORBIDDEN");
        if(ch.owner()!=null&&command.actorType()!=ActorType.HUMAN)throw fail(403,"PERSONAL_CHANNEL_POLICY_PENDING");
        if(!policy.outbound(c,ch,command))throw fail(403,"FORBIDDEN");
        // Human replays must not reveal content from a stale offer or episode.
        if(command.actorType()==ActorType.HUMAN)requireCurrentHuman(c,ch,command.actorId(),command.episodeId());
        String hash=ref==null?hash(command):hash(List.of(command,ref.canonical()));var old=repo.find(command.id(),true);
        if(old.isPresent()){
            Stored s=old.get();
            if(!s.message().conversationId().equals(c.id())||!s.commandHash().equals(hash))throw collision();
            return new AppendResult(s.message(),true);
        }
        open(c,command.episodeId());
        if(!repo.fakeSendAvailable(c.channelId()))throw fail(503,"CHANNEL_UNAVAILABLE");
        if(command.actorType()==ActorType.HUMAN&&c.state()!=State.IN_PROGRESS)throw fail(409,"CONVERSATION_STATE_CONFLICT");
        Instant now=clock.instant();
        Message m=new Message(command.id(),c.id(),c.episodeId(),repo.sequence(c.id()),Direction.OUTBOUND,command.actorType(),
            command.actorId(),command.type(),command.text(),List.of(),Status.QUEUED,now,null,now,null,null,null);
        Stored s=new Stored(m,c.channelId(),null,hash,ref==null?null:ref.canonical());repo.insert(s);
        effects.queued(c,m);success(s,"message.queued",null,command.actorId(),correlation,now);
        return new AppendResult(m,false);
    }
    /** Worker A210 supplies verified outcome and lease checks, A209 handles pending receipts.
     * Updates target the original episode even when conversation is closed/reopened. */
    public Message updateDelivery(UUID conversationId,UUID messageId,DeliveryUpdate in,UUID correlation){
        if(messageId==null||in==null||in.status()==null||in.occurredAt()==null||correlation==null)throw bad();
        if(in.providerMessageId()!=null)token(in.providerMessageId());
        if(in.failureCode()!=null&&!in.failureCode().matches("[A-Z0-9_]{1,80}"))throw bad();
        Conversation c=locked(conversationId);ChannelRef ch=fake(c);
        Stored old=repo.find(messageId,true).orElseThrow(MessageStore::missing);
        Message m=old.message();
        if(!m.conversationId().equals(c.id())||!old.channelId().equals(c.channelId()))throw missing();
        if(!policy.delivery(c,ch,m,in))throw fail(403,"FORBIDDEN");
        if(m.direction()!=Direction.OUTBOUND)throw fail(409,"INVALID_MESSAGE_TRANSITION");
        if(old.providerMessageId()!=null&&in.providerMessageId()!=null&&!old.providerMessageId().equals(in.providerMessageId()))throw collision();
        if(m.acceptedAt()!=null&&in.acceptedAt()!=null&&!m.acceptedAt().equals(in.acceptedAt()))throw collision();
        String provider=old.providerMessageId()==null?in.providerMessageId():old.providerMessageId();
        Instant accepted=m.acceptedAt()==null?in.acceptedAt():m.acceptedAt();
        boolean proven=provider!=null&&accepted!=null&&!accepted.isBefore(m.createdAt())&&!accepted.isAfter(in.occurredAt());
        // Pre-dispatch failure is a local refusal, never proof of provider rejection.
        if((m.status()==Status.QUEUED||m.status()==Status.FAILED_RETRYABLE)&&in.status()==Status.FAILED_FINAL&&
            !"AUTHORIZATION_REVOKED".equals(in.failureCode()))throw fail(409,"INVALID_MESSAGE_TRANSITION");
        Status next=MessageStates.next(m.status(),in.status(),proven);
        // A late provider confirmation is historical evidence, not a new dispatch.
        // Starting/requeuing an old command requires the current accepted assignment.
        if(next!=m.status()&&(next==Status.SENDING||next==Status.QUEUED)){
            open(c,m.episodeId());
            if(m.actorType()==ActorType.HUMAN)requireCurrentHuman(c,ch,m.actorId(),m.episodeId());
            else if(ch.owner()!=null)throw fail(403,"PERSONAL_CHANNEL_POLICY_PENDING");
            if(next==Status.SENDING&&!repo.fakeSendAvailable(c.channelId()))throw fail(503,"CHANNEL_UNAVAILABLE");
        }
        if(next==m.status())return m;
        if(MessageStates.success(next)&&!proven)throw fail(409,"ACCEPTANCE_EVIDENCE_REQUIRED");
        if(!MessageStates.success(next)&&(in.acceptedAt()!=null||in.providerMessageId()!=null))throw bad();
        boolean failed=next==Status.FAILED_RETRYABLE||next==Status.FAILED_FINAL||next==Status.UNKNOWN;
        if(failed!=(in.failureCode()!=null))throw bad();
        if(provider!=null&&repo.provider(c.channelId(),provider,Direction.OUTBOUND).filter(s->!s.message().id().equals(m.id())).isPresent())throw collision();
        Instant delivery=m.deliveryUpdatedAt()!=null&&m.deliveryUpdatedAt().isAfter(in.occurredAt())?m.deliveryUpdatedAt():in.occurredAt();
        Message changed=new Message(m.id(),m.conversationId(),m.episodeId(),m.sequence(),m.direction(),m.actorType(),m.actorId(),
            m.type(),m.text(),m.attachments(),next,m.occurredAt(),m.receivedAt(),m.createdAt(),accepted,delivery,in.failureCode());
        Stored s=new Stored(changed,old.channelId(),provider,old.commandHash(),old.contentRef());
        repo.update(old,s);effects.delivery(c,m,changed);
        success(s,MessageStates.success(next)&&!MessageStates.success(m.status())?"message.accepted":"message.status_changed",m.status(),null,correlation,clock.instant());
        return changed;
    }
}

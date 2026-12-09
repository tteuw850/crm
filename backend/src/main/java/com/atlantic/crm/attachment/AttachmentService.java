package com.atlantic.crm.attachment;
import com.atlantic.crm.channel.ChannelAccess;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import com.atlantic.crm.conversation.ConversationModel.ChannelRef;
import com.atlantic.crm.conversation.ConversationPolicy;
import com.atlantic.crm.message.MessagePolicy;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.util.*;
import java.io.InputStream;
import java.time.Clock;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.attachment.AttachmentModel.*;
import static com.atlantic.crm.attachment.AttachmentPorts.*;

public final class AttachmentService {
    private final AttachmentRepository repo;
    private final ChannelAccess channels;
    private final ConversationPolicy conversations;
    private final MessagePolicy messages;
    private final Policy policy;
    private final Sessions sessions;
    private final Audit audit;
    private final Idempotency receipts;
    private final PrivateStorage storage;
    private final ContentInspector inspector;
    private final AttachmentPorts.Scanner scanner;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public AttachmentService(AttachmentRepository repo,ChannelAccess channels,ConversationPolicy conversations,MessagePolicy messages,
        Policy policy,Sessions sessions,Audit audit,Idempotency receipts,PrivateStorage storage,ContentInspector inspector,
        AttachmentPorts.Scanner scanner,ObjectMapper json,Clock clock,PlatformTransactionManager tm){
        this.repo=Objects.requireNonNull(repo);this.channels=Objects.requireNonNull(channels);this.conversations=Objects.requireNonNull(conversations);
        this.messages=Objects.requireNonNull(messages);this.policy=Objects.requireNonNull(policy);this.sessions=Objects.requireNonNull(sessions);
        this.audit=Objects.requireNonNull(audit);this.receipts=Objects.requireNonNull(receipts);this.storage=Objects.requireNonNull(storage);
        this.inspector=Objects.requireNonNull(inspector);this.scanner=Objects.requireNonNull(scanner);this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(tm);independent=new TransactionTemplate(tm);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private static IdentityException missing(){return fail(404,"NOT_FOUND");}
    private record Context(Principal principal,ChannelAccess.Scope scope,Conversation conversation,ChannelRef channel){}
    private Context context(UUID conversationId,AtomicReference<Principal> actor){
        Principal p=sessions.current();if(p==null||p.userId()==null)throw fail(401,"SESSION_REQUIRED");
        actor.set(p);return context(p,conversationId,true);
    }
    private Context context(Principal p,UUID conversationId,boolean requireSession){
        var scope=channels.lockAndResolve(p);
        if(requireSession&&!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
        if(conversationId==null)throw AttachmentValidation.bad();
        Conversation c=repo.conversation(conversationId).orElseThrow(AttachmentService::missing);
        ChannelRef ch=repo.channel(c.channelId()).orElseThrow(AttachmentService::missing);
        var read=conversations.readScope(p,scope);
        if(!scope.has("channel.read")||!scope.has("conversation.read")||!scope.teamIds().contains(c.teamId())||
            ch.teams().isEmpty()||!ch.teams().contains(c.teamId())||!scope.teamIds().containsAll(ch.teams())||
            ("WHATSAPP_PERSONAL".equals(ch.kind())&&(!scope.has("channel.personal.access")||ch.owner()==null||!scope.personalReadOwners().contains(ch.owner())))||
            !conversations.approved(p,"conversation.read",c)||(c.contactId()!=null&&!conversations.contactVisible(p,c.contactId(),c.teamId()))||
            !(read==ConversationPolicy.ReadScope.TEAM||((read==ConversationPolicy.ReadScope.OWN||read==ConversationPolicy.ReadScope.ELIGIBLE_QUEUE)&&p.userId().equals(c.assigneeId()))))throw missing();
        if(!scope.has("message.read")||!messages.readContent(p,c))throw fail(403,"FORBIDDEN");
        return new Context(p,scope,c,ch);
    }
    private void createAllowed(Context x){
        if(!x.scope().has("attachment.create")||!policy.create(x.principal(),x.conversation()))throw fail(403,"FORBIDDEN");
        if(!x.principal().userId().equals(x.conversation().assigneeId())||
            ("WHATSAPP_PERSONAL".equals(x.channel().kind())&&!x.principal().userId().equals(x.channel().owner())))throw fail(403,"FORBIDDEN");
        if(!"FAKE".equals(x.channel().mode())||x.conversation().state()!=com.atlantic.crm.conversation.ConversationModel.State.IN_PROGRESS)
            throw fail(409,"ATTACHMENT_CONTEXT_PENDING");
    }
    private static long checkedSize(Attachment a){
        if(a.sizeBytes()<1||a.sizeBytes()>10L*1024*1024)throw fail(503,"ATTACHMENT_INTEGRITY_ERROR");
        return a.sizeBytes();
    }
    private Stored find(Context x,UUID id){
        if(id==null)throw AttachmentValidation.bad();
        return repo.find(x.conversation().id(),x.channel().id(),id).orElseThrow(AttachmentService::missing);
    }
    private void success(Context x,String action,UUID id,UUID correlation){
        audit.success(new Event(x.principal().userId(),action,"ATTACHMENT",id,"SUCCESS",null,correlation,clock.instant(),Map.of()));
    }
    private <T>T execute(String action,UUID correlation,AtomicReference<Principal> actor,Supplier<T> body){
        try{return tx.execute(t->body.get());}
        catch(RuntimeException ex){
            IdentityException safe=ex instanceof IdentityException e?e:fail(503,"ATTACHMENT_DEPENDENCY_UNAVAILABLE");
            try{independent.executeWithoutResult(t->audit.deniedOrFailed(new Event(actor.get()==null?null:actor.get().userId(),action,
                "ATTACHMENT",null,Set.of(401,403,404).contains(safe.status())?"DENIED":"FAILURE",safe.code(),correlation,clock.instant(),Map.of())));}
            catch(RuntimeException e){throw fail(503,"ATTACHMENT_AUDIT_UNAVAILABLE");}
            throw safe;
        }
    }
    private record Canonical(String fileName,String mimeType,long sizeBytes,String sha256){}
    public Receipt upload(UUID conversationId,String key,String filename,String declared,Supplier<InputStream> input){
        UUID correlation=UUID.randomUUID();AtomicReference<Principal> actor=new AtomicReference<>();
        String action="POST /conversations/{id}/attachments";
        return execute(action,correlation,actor,()->{
            Context x=context(conversationId,actor);createAllowed(x);
            String k=AttachmentValidation.key(key),name=AttachmentValidation.name(filename);
            Rules rules=policy.rules(x.principal(),x.conversation()).orElseThrow(()->fail(403,"ATTACHMENT_POLICY_PENDING"));
            byte[] bytes=AttachmentValidation.bytes(input.get(),rules);
            String mime=AttachmentValidation.type(bytes,name,declared,rules,inspector),sha=AttachmentValidation.sha(bytes);
            String hash=AttachmentValidation.sha(json.writeValueAsBytes(new Canonical(name,mime,bytes.length,sha)));
            Receipt result=receipts.execute(new Key(x.principal().userId(),"POST","/api/v1/conversations/"+conversationId+"/attachments",k),hash,clock.instant(),()->{
                UUID id=UUID.randomUUID();
                Attachment pending=new Attachment(id,mime,bytes.length,name,sha,State.PENDING);
                repo.insert(new Stored(pending,conversationId,x.channel().id(),null,x.principal().userId(),clock.instant()));
                Verdict verdict=scanner.inspect(bytes.clone(),mime);
                if(verdict==null||verdict==Verdict.UNAVAILABLE)throw fail(503,"ATTACHMENT_SCAN_UNAVAILABLE");
                State state=verdict==Verdict.CLEAN?State.READY:State.REJECTED;
                if(state==State.READY)storage.put(id,bytes.clone());
                repo.finish(id,state);
                success(x,state==State.READY?action:"ATTACHMENT_QUARANTINED",id,correlation);
                return new Receipt(201,json.writeValueAsString(new Attachment(id,mime,bytes.length,name,sha,state)));
            });
            Attachment original=json.readValue(result.json(),Attachment.class);
            Stored current=find(x,original.id());
            if(!current.creatorId().equals(x.principal().userId())||!policy.read(x.principal(),x.conversation(),current))throw missing();
            if(!current.attachment().equals(original))throw fail(409,"ATTACHMENT_STATE_CONFLICT");
            return result;
        });
    }
    /** Internal-only composition. Caller owns idempotency, transaction and audit rollback.
     * No multipart route, external upload, scanner bypass, or storage outside the transaction. */
    public Attachment storeInternalPdf(UUID conversationId,String filename,byte[] document,UUID correlation){
        repo.requireTx();if(document==null||correlation==null)throw AttachmentValidation.bad();
        Context x=context(conversationId,new AtomicReference<>());createAllowed(x);
        if(!x.scope().has("attachment.read")||!x.scope().has("message.send"))throw fail(403,"FORBIDDEN");
        Rules rules=policy.rules(x.principal(),x.conversation()).orElseThrow(()->fail(403,"ATTACHMENT_POLICY_PENDING"));
        String name=AttachmentValidation.name(filename);
        byte[] bytes=AttachmentValidation.bytes(new java.io.ByteArrayInputStream(document),rules);
        String mime=AttachmentValidation.type(bytes,name,"application/pdf",rules,inspector),sha=AttachmentValidation.sha(bytes);
        if(!"application/pdf".equals(mime))throw fail(415,"ATTACHMENT_TYPE_UNSUPPORTED");
        Verdict verdict=scanner.inspect(bytes.clone(),mime);
        if(verdict==null||verdict==Verdict.UNAVAILABLE)throw fail(503,"ATTACHMENT_SCAN_UNAVAILABLE");
        if(verdict!=Verdict.CLEAN)throw fail(409,"ATTACHMENT_NOT_READY");
        UUID id=UUID.randomUUID();
        Attachment pending=new Attachment(id,mime,bytes.length,name,sha,State.PENDING);
        repo.insert(new Stored(pending,conversationId,x.channel().id(),null,x.principal().userId(),clock.instant()));
        storage.put(id,bytes.clone());repo.finish(id,State.READY);
        success(x,"ATTACHMENT_INTERNAL_PDF",id,correlation);
        return new Attachment(id,mime,bytes.length,name,sha,State.READY);
    }
    public void authorizePrivateHistory(UUID conversationId,UUID attachmentId){
        repo.requireTx();Context x=context(conversationId,new AtomicReference<>());Stored s=find(x,attachmentId);
        if(!x.scope().has("attachment.read")||!policy.read(x.principal(),x.conversation(),s)||s.messageId()==null||s.attachment().state()!=State.READY)throw fail(403,"FORBIDDEN");
    }
    public Download download(UUID conversationId,UUID attachmentId){
        UUID correlation=UUID.randomUUID();AtomicReference<Principal> actor=new AtomicReference<>();
        String action="GET /conversations/{id}/attachments/{attachmentId}";
        return execute(action,correlation,actor,()->{
            Context x=context(conversationId,actor);Stored s=find(x,attachmentId);
            if(s.messageId()==null&&!s.creatorId().equals(x.principal().userId()))throw missing();
            if(!x.scope().has("attachment.read")||!policy.read(x.principal(),x.conversation(),s))throw fail(403,"FORBIDDEN");
            Attachment a=s.attachment();
            if(a.state()!=State.READY)throw fail(409,"ATTACHMENT_NOT_READY");
            byte[] bytes=storage.get(a.id(),checkedSize(a)).orElseThrow(()->fail(503,"ATTACHMENT_STORAGE_UNAVAILABLE"));
            if(bytes.length!=a.sizeBytes()||!AttachmentValidation.sha(bytes).equals(a.sha256()))throw fail(503,"ATTACHMENT_INTEGRITY_ERROR");
            success(x,action,a.id(),correlation);
            return new Download(a,bytes);
        });
    }
    /** A210 internal verification of an already inspected READY PDF; never grants or uploads.
     * Origin is the captured human identity, not the technical worker's session. */
    public void verifyOutboxDocument(Principal origin,UUID conversationId,UUID attachmentId,UUID linkedMessage,String digest){
        repo.requireTx();if(origin==null||digest==null||!digest.matches("[0-9a-f]{64}"))throw fail(403,"FORBIDDEN");
        Context x=context(origin,conversationId,false);createAllowed(x);Stored s=find(x,attachmentId);
        if(!s.creatorId().equals(origin.userId())||!x.scope().has("message.send")||!x.scope().has("attachment.read")||!policy.read(origin,x.conversation(),s))throw fail(403,"FORBIDDEN");
        Attachment a=s.attachment();Rules rules=policy.rules(origin,x.conversation()).orElseThrow(()->fail(403,"ATTACHMENT_POLICY_PENDING"));
        if(a.state()!=State.READY||!"application/pdf".equals(a.mimeType())||!digest.equals(a.sha256())||
           !rules.extensions().getOrDefault("application/pdf",Set.of()).contains("pdf")||a.sizeBytes()>rules.maxBytes())throw fail(409,"DOCUMENT_REFERENCE_CONFLICT");
        if(linkedMessage!=null&&(!linkedMessage.equals(s.messageId())||!policy.link(origin,x.conversation(),s,linkedMessage)))throw fail(403,"FORBIDDEN");
        byte[] bytes=storage.get(a.id(),checkedSize(a)).orElseThrow(()->fail(503,"ATTACHMENT_STORAGE_UNAVAILABLE"));
        if(bytes.length!=a.sizeBytes()||!AttachmentValidation.sha(bytes).equals(digest))throw fail(503,"ATTACHMENT_INTEGRITY_ERROR");
    }
    /** A210 invokes within the same transaction as its authorized queued message/outbox.
     * No independent commit. Caller audits denied/failure after rollback. */
    public void linkToQueuedMessage(UUID conversationId,UUID attachmentId,UUID messageId,UUID correlation){
        repo.requireTx();
        if(messageId==null||correlation==null)throw AttachmentValidation.bad();
        Context x=context(conversationId,new AtomicReference<>());
        createAllowed(x);Stored s=find(x,attachmentId);
        if(!s.creatorId().equals(x.principal().userId()))throw missing();
        if(!x.scope().has("message.send")||!policy.link(x.principal(),x.conversation(),s,messageId))throw fail(403,"FORBIDDEN");
        if(!repo.messageMatches(x.conversation(),messageId,x.principal().userId()))throw missing();
        if(s.attachment().state()!=State.READY)throw fail(409,"ATTACHMENT_NOT_READY");
        if(messageId.equals(s.messageId()))return;
        if(s.messageId()!=null)throw fail(409,"ATTACHMENT_LINK_CONFLICT");
        byte[] bytes=storage.get(attachmentId,checkedSize(s.attachment())).orElseThrow(()->fail(503,"ATTACHMENT_STORAGE_UNAVAILABLE"));
        if(bytes.length!=s.attachment().sizeBytes()||!AttachmentValidation.sha(bytes).equals(s.attachment().sha256()))throw fail(503,"ATTACHMENT_INTEGRITY_ERROR");
        repo.link(s,messageId);success(x,"ATTACHMENT_LINKED",attachmentId,correlation);
    }
}

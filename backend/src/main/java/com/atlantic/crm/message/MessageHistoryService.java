package com.atlantic.crm.message;
import com.atlantic.crm.channel.ChannelAccess;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import com.atlantic.crm.conversation.ConversationModel.ChannelRef;
import com.atlantic.crm.conversation.ConversationPolicy;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.util.*;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import static com.atlantic.crm.message.MessageModel.*;

/** Content is never exposed by merely being eligible for the conversation queue. */
public final class MessageHistoryService {
    private final MessageRepository repo;
    private final ChannelAccess channels;
    private final ConversationPolicy conversations;
    private final MessagePolicy policy;
    private final Sessions sessions;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public MessageHistoryService(MessageRepository repo,ChannelAccess channels,ConversationPolicy conversations,
        MessagePolicy policy,Sessions sessions,Audit audit,IdentityCursor cursor,Clock clock,PlatformTransactionManager tm){
        this.repo=Objects.requireNonNull(repo);this.channels=Objects.requireNonNull(channels);this.conversations=Objects.requireNonNull(conversations);
        this.policy=Objects.requireNonNull(policy);this.sessions=Objects.requireNonNull(sessions);this.audit=Objects.requireNonNull(audit);
        this.cursor=Objects.requireNonNull(cursor);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(tm);independent=new TransactionTemplate(tm);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private static IdentityException missing(){return fail(404,"NOT_FOUND");}
    private static IdentityException bad(){return fail(400,"INVALID_INPUT");}
    public Page list(UUID id,int limit,String token){
        UUID correlation=UUID.randomUUID();AtomicReference<Principal> actor=new AtomicReference<>();
        try{return tx.execute(t->{
            Principal p=sessions.current();if(p==null||p.userId()==null)throw fail(401,"SESSION_REQUIRED");
            actor.set(p);var scope=channels.lockAndResolve(p);
            if(!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
            if(id==null||limit<1||limit>100)throw bad();
            Conversation c=repo.conversation(id,true).orElseThrow(MessageHistoryService::missing);
            ChannelRef ch=repo.channel(c.channelId()).orElseThrow(MessageHistoryService::missing);
            var read=conversations.readScope(p,scope);
            if(!scope.has("channel.read")||!scope.has("conversation.read")||!scope.teamIds().contains(c.teamId())
                ||ch.teams().isEmpty()||!ch.teams().contains(c.teamId())||!scope.teamIds().containsAll(ch.teams())
                ||("WHATSAPP_PERSONAL".equals(ch.kind())&&(!scope.has("channel.personal.access")
                    ||ch.owner()==null||!scope.personalReadOwners().contains(ch.owner())))
                ||!conversations.approved(p,"conversation.read",c)
                ||(c.contactId()!=null&&!conversations.contactVisible(p,c.contactId(),c.teamId()))
                ||!(read==ConversationPolicy.ReadScope.TEAM||
                   (read==ConversationPolicy.ReadScope.OWN||read==ConversationPolicy.ReadScope.ELIGIBLE_QUEUE)&&p.userId().equals(c.assigneeId())))throw missing();
            if(!scope.has("message.read")||!policy.readContent(p,c))throw fail(403,"FORBIDDEN");
            String binding=p.userId()+"|"+p.authzVersion()+"|messages|"+id+"|"+c.channelId()+"|"+c.teamId()+"|"+c.assigneeId()
                +"|"+read+"|"+limit+"|"+new TreeSet<>(scope.capabilities())+"|"+new TreeSet<>(scope.teamIds())+"|"+new TreeSet<>(scope.personalReadOwners())+"|"+conversations.authorizationBinding(p)+"|"+c.episodeId()+"|"+c.version();
            UUID last=cursor.decode(binding,token);long after=0;
            if(last!=null){
                var m=repo.find(last,false).orElseThrow(MessageHistoryService::bad);
                if(!m.message().conversationId().equals(id)||!m.channelId().equals(c.channelId()))throw bad();
                after=m.message().sequence();
            }
            List<Stored> rows=repo.list(id,after,limit+1);
            List<Message> items=new ArrayList<>();
            for(Stored row:rows){
                if(!row.channelId().equals(c.channelId()))throw fail(503,"MESSAGE_INTEGRITY_ERROR");
                if(items.size()<limit)items.add(row.message());
            }
            String next=rows.size()>limit?cursor.encode(binding,items.getLast().id()):null;
            audit.success(new Event(p.userId(),"GET /conversations/{id}/messages","CONVERSATION",id,"SUCCESS",null,correlation,clock.instant(),Map.of()));
            return new Page(items,next);
        });}catch(RuntimeException ex){
            IdentityException safe=ex instanceof IdentityException e?e:fail(503,"MESSAGE_DEPENDENCY_UNAVAILABLE");
            try{independent.executeWithoutResult(t->audit.deniedOrFailed(new Event(actor.get()==null?null:actor.get().userId(),
                "GET /conversations/{id}/messages","CONVERSATION",null,Set.of(401,403,404).contains(safe.status())?"DENIED":"FAILURE",
                safe.code(),correlation,clock.instant(),Map.of())));}
            catch(RuntimeException e){throw fail(503,"MESSAGE_AUDIT_UNAVAILABLE");}
            throw safe;
        }
    }
}

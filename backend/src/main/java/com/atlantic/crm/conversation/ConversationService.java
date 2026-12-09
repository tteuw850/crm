package com.atlantic.crm.conversation;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.channel.ChannelAccess;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.conversation.ConversationModel.*;
import static com.atlantic.crm.conversation.ConversationPolicy.ReadScope;

public final class ConversationService {
    private final ConversationRepository repo;
    private final ChannelAccess channels;
    private final ConversationPolicy policy;
    private final Sessions sessions;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate tx,independent;
    public ConversationService(ConversationRepository repo,ChannelAccess channels,ConversationPolicy policy,
            Sessions sessions,Idempotency receipts,Audit audit,IdentityCursor cursor,Clock clock,ObjectMapper json,PlatformTransactionManager tm){
        this.repo=Objects.requireNonNull(repo);this.channels=Objects.requireNonNull(channels);this.policy=Objects.requireNonNull(policy);
        this.sessions=Objects.requireNonNull(sessions);this.receipts=Objects.requireNonNull(receipts);this.audit=Objects.requireNonNull(audit);
        this.cursor=Objects.requireNonNull(cursor);this.clock=Objects.requireNonNull(clock);this.json=Objects.requireNonNull(json);
        tx=new TransactionTemplate(tm);independent=new TransactionTemplate(tm);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private record Context(Principal p,ChannelAccess.Scope scope,ReadScope read,UUID correlation){}
    private static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private static IdentityException missing(){return fail(404,"NOT_FOUND");}
    private static IdentityException forbidden(){return fail(403,"FORBIDDEN");}
    private static String capability(Action a){return "conversation."+a.name().toLowerCase(Locale.ROOT);}
    private <T>T boundary(String action,Function<Context,T> work){
        AtomicReference<Principal> actor=new AtomicReference<>();UUID correlation=UUID.randomUUID();
        try{return tx.execute(s->{
            Principal p=sessions.current();if(p==null||p.userId()==null)throw fail(401,"SESSION_REQUIRED");
            actor.set(p);var scope=Objects.requireNonNull(channels.lockAndResolve(p));
            if(!p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
            ReadScope read=Objects.requireNonNull(policy.readScope(p,scope));
            return work.apply(new Context(p,scope,read,correlation));
        });}catch(RuntimeException ex){
            IdentityException safe=safe(ex);
            try{independent.executeWithoutResult(s->audit.deniedOrFailed(new Event(actor.get()==null?null:actor.get().userId(),
                action,"CONVERSATION",null,Set.of(401,403,404,409).contains(safe.status())?"DENIED":"FAILURE",
                safe.code(),correlation,clock.instant(),Map.of())));}
            catch(RuntimeException e){throw fail(503,"CONVERSATION_AUDIT_UNAVAILABLE");}
            throw safe;
        }
    }
    private static IdentityException safe(RuntimeException ex){
        if(ex instanceof IdentityException e)return e;
        for(Throwable t=ex;t!=null;t=t.getCause())
            if(t instanceof java.sql.SQLException sql&&Set.of("23505","23503","40001","40P01").contains(Objects.toString(sql.getSQLState(),"")))
                return fail(409,"PERSISTENCE_CONFLICT");
        return fail(503,"CONVERSATION_DEPENDENCY_UNAVAILABLE");
    }
    private boolean channelVisible(Context c,ChannelRef ch){
        return c.scope.has("channel.read")&&!ch.teams().isEmpty()&&c.scope.teamIds().containsAll(ch.teams())
            &&(!"WHATSAPP_PERSONAL".equals(ch.kind())||(c.scope.has("channel.personal.access")
            &&ch.owner()!=null&&c.scope.personalReadOwners().contains(ch.owner())));
    }
    private ChannelRef channel(Context c,UUID id){
        ChannelRef ch=repo.channel(id).orElseThrow(ConversationService::missing);
        if(!channelVisible(c,ch))throw missing();return ch;
    }
    private boolean eligible(Context c,UUID candidate,UUID team,ChannelRef ch){
        return candidate!=null&&ch.teams().contains(team)&&channels.eligibleOwner(candidate,List.of(team))
            &&(!"WHATSAPP_PERSONAL".equals(ch.kind())||candidate.equals(ch.owner()))
            &&policy.eligible(c.p,candidate,team,ch);
    }
    private boolean visible(Context c,Conversation v,ChannelRef ch){
        if(!c.scope.has("conversation.read")||!channelVisible(c,ch)||!ch.teams().contains(v.teamId())||
            !c.scope.teamIds().contains(v.teamId())||!policy.approved(c.p,"conversation.read",v))return false;
        if(v.contactId()!=null&&!policy.contactVisible(c.p,v.contactId(),v.teamId()))return false;
        return switch(c.read){
            case TEAM->true;
            case OWN->c.p.userId().equals(v.assigneeId());
            case ELIGIBLE_QUEUE->c.p.userId().equals(v.assigneeId())||(v.assigneeId()==null&&
                (v.state()==State.WAITING||v.state()==State.ESCALATED)&&eligible(c,c.p.userId(),v.teamId(),ch));
            case NONE->false;
        };
    }
    private Conversation existing(Context c,UUID id,boolean lock){
        Conversation v=repo.get(id,lock).orElseThrow(ConversationService::missing);
        if(!visible(c,v,channel(c,v.channelId())))throw missing();return v;
    }
    private boolean actionGrant(Context c,Conversation v,ChannelRef ch,Action a){
        return c.scope.has(capability(a))&&policy.approved(c.p,capability(a),v)
            &&(!"WHATSAPP_PERSONAL".equals(ch.kind())||policy.personalAction(c.p,a,ch))
            &&(a==Action.CLAIM||c.read==ReadScope.TEAM||c.p.userId().equals(v.assigneeId()));
    }
    private Set<Action> actions(Context c,Conversation v,ChannelRef ch){
        EnumSet<Action> out=EnumSet.noneOf(Action.class);
        for(Action a:Action.values())if(ConversationTransitions.permits(v.state(),a)&&actionGrant(c,v,ch,a)
            &&(a!=Action.CLAIM||(v.assigneeId()==null||v.assigneeId().equals(c.p.userId()))
                &&eligible(c,c.p.userId(),v.teamId(),ch)))out.add(a);
        return out;
    }
    private View view(Context c,Conversation v,ChannelRef ch){
        var permitted=actions(c,v,ch);
        if(policy.metadataOnly(c.p,v)){
            v=new Conversation(v.id(),v.channelId(),null,null,null,v.teamId(),v.assigneeId(),v.state(),v.version(),
                v.episodeId(),v.createdAt(),v.updatedAt(),v.lastActivityAt(),v.waitingSince(),null,v.closedAt());
        }
        return new View(v,permitted);
    }
    public View get(UUID id){return boundary("GET /conversations/{id}",c->{
        Conversation v=existing(c,id,false);return view(c,v,channel(c,v.channelId()));
    });}
    public record RoutingSummary(com.atlantic.crm.routing.RoutingLifecycle.CycleState state,int expiredAttempts,
                                 Instant deadlineAt,Instant nextCheckAt,Instant escalatedAt){}
    public Optional<RoutingSummary> routingSummary(UUID conversation){
        return boundary("GET /conversations/{id}/routing",c->{
            if(!policy.remoteSearchApproved())throw forbidden();
            Conversation v=existing(c,conversation,true);
            var projection=repo.routingSummary(v);
            if(!c.p.equals(sessions.current())||!visible(c,v,channel(c,v.channelId())))throw missing();
            success(c,"GET /conversations/{id}/routing",v,null);
            return projection;
        });
    }
    public record CustomerSummary(UUID id,String name,String city,String uf,UUID portfolioOwnerId,
                                  String portfolioOwner,UUID teamId,String teamLabel){}
    public Optional<CustomerSummary> customerSummary(UUID conversation){
        return boundary("GET /conversations/{id}/customer",c->{
            Conversation v=existing(c,conversation,true);
            if(policy.metadataOnly(c.p,v))throw forbidden();
            if(v.contactId()==null)return Optional.empty();
            var summary=repo.customerSummary(v.contactId(),v.teamId()).orElseThrow(ConversationService::missing);
            if(!policy.contactVisible(c.p,v.contactId(),v.teamId()))throw missing();
            if(!c.p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
            success(c,"GET /conversations/{id}/customer",v,null);
            return Optional.of(summary);
        });
    }
    private String hash(Object input){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private record Position(Instant at,UUID id){}
    private String scopeKey(Context c,Filter f){
        return c.p.userId()+"|"+c.p.authzVersion()+"|conversations|"+c.read+"|"+new TreeSet<>(c.scope.capabilities())
            +"|"+new TreeSet<>(c.scope.teamIds())+"|"+new TreeSet<>(c.scope.personalReadOwners())+"|"+
            policy.authorizationBinding(c.p)+"|"+hash(new Filter(f.state(),f.channelId(),f.teamId(),f.assigneeId(),f.waiting(),f.q(),f.limit(),null));
    }
    private Position decode(String scope,String token){
        if(token==null)return new Position(null,null);
        if(token.length()>200)throw ConversationInput.bad();
        try{
            int sep=token.indexOf('|');if(sep<=0)throw ConversationInput.bad();
            Instant at=Instant.parse(token.substring(0,sep));
            return new Position(at,cursor.decode(scope+"|"+at,token.substring(sep+1)));
        }catch(java.time.format.DateTimeParseException e){throw ConversationInput.bad();}
    }
    private static String normalized(String s){
        return java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);
    }
    private boolean matchesSearch(Context c,Conversation v,ChannelRef ch,String q){
        if(q==null)return true;
        String term=normalized(q.strip());
        if(term.isEmpty())return false;
        String metadata=v.id()+" "+v.channelId()+" "+v.teamId()+" "+Objects.toString(v.assigneeId(),"")+" "+v.state()+" "+ch.kind();
        if(normalized(metadata).contains(term))return true;
        var labels=repo.inboxLabels(v);
        if(normalized(labels.channel()+" "+labels.team()+" "+Objects.toString(labels.assignee(),"")).contains(term))return true;
        if(policy.metadataOnly(c.p,v)||v.contactId()==null||!policy.contactVisible(c.p,v.contactId(),v.teamId()))return false;
        return repo.customerSummary(v.contactId(),v.teamId()).filter(x->policy.contactVisible(c.p,v.contactId(),v.teamId()))
            .map(x->normalized(Objects.toString(x.name(),"")).contains(term)).orElse(false);
    }
    public Page list(Filter raw){return boundary("GET /conversations",c->listPage(c,raw));}
    private Page listPage(Context c,Filter raw){
        if(!c.scope.has("channel.read")||!c.scope.has("conversation.read")||c.read==ReadScope.NONE)throw forbidden();
        Filter f=ConversationInput.filter(raw);if(f.q()!=null&&!policy.remoteSearchApproved())throw fail(409,"SEARCH_POLICY_PENDING");
        String scope=scopeKey(c,f);Position pos=decode(scope,f.cursor());
        List<View> items=new ArrayList<>();
        while(items.size()<=f.limit()){
            List<Conversation> rows=repo.scan(c.scope,c.read,c.p.userId(),f,pos.at(),pos.id(),100);
            for(Conversation v:rows){
                ChannelRef ch=repo.channel(v.channelId()).orElse(null);
                if(ch!=null&&visible(c,v,ch)&&matchesSearch(c,v,ch,f.q()))items.add(view(c,v,ch));
                if(items.size()>f.limit())break;
            }
            if(items.size()>f.limit()||rows.size()<100)break;
            Conversation last=rows.getLast();pos=new Position(last.updatedAt(),last.id());
        }
        String next=null;
        if(items.size()>f.limit()){
            items.removeLast();Conversation last=items.getLast().conversation();
            next=last.updatedAt()+"|"+cursor.encode(scope+"|"+last.updatedAt(),last.id());
        }
        return new Page(List.copyOf(items),next);
    }
    /** Internal UI projection, deliberately not registered as a controller. */
    public record InboxRow(UUID id,long version,State state,String channelLabel,String teamLabel,String assigneeLabel,
        String customerLabel,Instant updatedAt,boolean metadataOnly,Instant deadlineAt,Integer expiredAttempts,
        Instant escalatedAt,com.atlantic.crm.routing.RoutingLifecycle.CycleState routingState){}
    public record InboxPage(List<InboxRow> items,String nextCursor){public InboxPage{items=List.copyOf(items);}}
    private InboxRow project(Context ctx,View view){
        Conversation c=view.conversation();
        var labels=repo.inboxLabels(c);
        boolean metadata=c.channelIdentityId()==null||policy.metadataOnly(ctx.p,c)||!ctx.scope.has("message.read");
        String customer=null;
        if(!metadata&&c.contactId()!=null&&policy.contactVisible(ctx.p,c.contactId(),c.teamId())){
            var summary=repo.customerSummary(c.contactId(),c.teamId());
            if(!policy.contactVisible(ctx.p,c.contactId(),c.teamId()))throw missing();
            customer=summary.map(CustomerSummary::name).orElse(null);
        }
        var routing=repo.routingSummary(c).orElse(null);
        if(!ctx.p.equals(sessions.current()))throw fail(401,"SESSION_REQUIRED");
        return new InboxRow(c.id(),c.version(),c.state(),labels.channel(),labels.team(),labels.assignee(),customer,c.updatedAt(),metadata,
            routing==null?null:routing.deadlineAt(),routing==null?null:routing.expiredAttempts(),routing==null?null:routing.escalatedAt(),
            routing==null?null:routing.state());
    }
    public InboxPage listInbox(Filter raw){return boundary("GET /conversations",c->{
        if(!policy.remoteSearchApproved())throw forbidden();
        var page=listPage(c,raw);
        return new InboxPage(page.items().stream().map(v->project(c,v)).toList(),page.nextCursor());
    });}
    public InboxRow getInbox(UUID id){return boundary("GET /conversations/{id}",c->{
        if(!policy.remoteSearchApproved())throw forbidden();
        var v=existing(c,id,true);return project(c,view(c,v,channel(c,v.channelId())));
    });}

    public record Mutation(UUID id,UUID channelId,UUID teamId,UUID assigneeId,State state,long version,UUID episodeId){}
    private Mutation mutation(Conversation v){
        return new Mutation(v.id(),v.channelId(),v.teamId(),v.assigneeId(),v.state(),v.version(),v.episodeId());
    }
    private Receipt record(Context c,String action,String route,String key,Object input,int status,Action transition,
                           Function<Context,Conversation> effect){
        boolean[] applied={false};
        Receipt result=receipts.execute(new Key(c.p.userId(),"POST",route,ConversationInput.key(key)),hash(input),clock.instant(),()->{
            Conversation v=effect.apply(c);applied[0]=true;
            return new Receipt(status,json.writeValueAsString(mutation(v)));
        });
        if(result.status()!=status||result.json()==null)throw fail(503,"INVALID_CONVERSATION_RECEIPT");
        if(!applied[0]){
            Mutation historic=json.readValue(result.json(),Mutation.class);
            Conversation now=existing(c,historic.id(),true);
            ChannelRef ch=channel(c,now.channelId());
            if(!historic.channelId().equals(now.channelId())||!c.scope.teamIds().contains(historic.teamId())||
                !ch.teams().contains(historic.teamId())||!historic.teamId().equals(now.teamId())||
                !Objects.equals(historic.assigneeId(),now.assigneeId()))throw missing();
            if(transition!=null&&!actionGrant(c,now,ch,transition))throw forbidden();
            if(transition==null&&(!c.scope.has("conversation.create")||!policy.approved(c.p,"conversation.create",now)))throw forbidden();
        }
        return result;
    }
    public Receipt create(Create input,String key){return boundary("POST /conversations",c->{
        if(input==null||input.channelId()==null||input.channelIdentityId()==null)throw ConversationInput.bad();
        if(!c.scope.has("conversation.create")||!c.scope.has("conversation.read"))throw forbidden();
        ChannelRef ch=channel(c,input.channelId());
        if(!"FAKE".equals(ch.mode())||ch.teams().size()!=1)throw fail(409,"CHANNEL_POLICY_PENDING");
        UUID team=ch.teams().getFirst();
        IdentityRef identity=repo.identity(ch.id(),input.channelIdentityId()).orElseThrow(ConversationService::missing);
        UUID contact=input.contactId()==null?identity.contactId():input.contactId();
        if(contact!=null&&(!Objects.equals(contact,identity.contactId())||!repo.contactExists(contact,team)||
            !policy.contactVisible(c.p,contact,team)))throw missing();
        Instant now=clock.instant();
        Conversation candidate=new Conversation(UUID.randomUUID(),ch.id(),identity.id(),contact,null,team,null,
            State.WAITING,0,UUID.randomUUID(),now,now,now,null,null,null);
        if(!visible(c,candidate,ch)||!policy.approved(c.p,"conversation.create",candidate))throw forbidden();
        if("WHATSAPP_PERSONAL".equals(ch.kind())&&!c.p.userId().equals(ch.owner()))throw forbidden();
        return record(c,"POST /conversations","/api/v1/conversations",key,input,201,null,ignored->{
            if(repo.activeExists(ch.id(),identity.id()))throw fail(409,"ACTIVE_CONVERSATION_CONFLICT");
            repo.insert(candidate);repo.event(null,candidate,"conversation.created",c.p.userId(),c.correlation);
            success(c,"POST /conversations",candidate,null);return candidate;
        });
    });}
    private void success(Context c,String action,Conversation v,String reason){
        audit.success(new Event(c.p.userId(),action,"CONVERSATION",v.id(),"SUCCESS",null,c.correlation,clock.instant(),
            reason==null?Map.of():Map.of("reason",reason)));
    }
    public Receipt change(UUID id,Action a,Change raw,String key){
        Objects.requireNonNull(a);
        String action="POST /conversations/{id}/"+a.name().toLowerCase(Locale.ROOT);
        return boundary(action,c->{
            Conversation old=existing(c,id,true);ChannelRef ch=channel(c,old.channelId());
            if(!actionGrant(c,old,ch,a))throw forbidden();
            Change input=ConversationInput.change(a,raw);
            if(a==Action.CLAIM&&!eligible(c,c.p.userId(),old.teamId(),ch))throw forbidden();
            if(a==Action.TRANSFER){
                if(!c.scope.teamIds().contains(input.targetTeamId())||!ch.teams().contains(input.targetTeamId()))throw missing();
                if(input.targetAssigneeId()!=null&&!eligible(c,input.targetAssigneeId(),input.targetTeamId(),ch))throw missing();
                if(old.contactId()!=null&&(!repo.contactExists(old.contactId(),input.targetTeamId())||
                    !policy.contactVisible(c.p,old.contactId(),input.targetTeamId())))throw missing();
            }
            return record(c,action,"/api/v1/conversations/"+id+"/"+a.name().toLowerCase(Locale.ROOT),key,input,200,a,ignored->{
                if(a==Action.CLAIM&&(!eligible(c,c.p.userId(),old.teamId(),ch)||
                    old.assigneeId()!=null&&!old.assigneeId().equals(c.p.userId())))throw fail(409,"CLAIM_CONFLICT");
                if(a==Action.REOPEN&&repo.activeExists(old.channelId(),old.channelIdentityId()))throw fail(409,"ACTIVE_CONVERSATION_CONFLICT");
                Conversation next=ConversationTransitions.apply(old,a,c.p.userId(),input,clock.instant());
                repo.update(old,next);
                String type=switch(a){case CLAIM->"conversation.claimed";case TRANSFER->"conversation.transferred";
                    case CLOSE->"conversation.closed";case REOPEN->"conversation.reopened";};
                repo.event(old,next,type,c.p.userId(),c.correlation);success(c,action,next,input.reason());return next;
            });
        });
    }
}

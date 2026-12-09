package com.atlantic.crm.opportunity;

import com.atlantic.crm.identity.*;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.opportunity.OpportunityModel.*;
import static com.atlantic.crm.opportunity.OpportunityErrors.*;
import static com.atlantic.crm.opportunity.JdbcOpportunityRepository.Access;
import static com.atlantic.crm.identity.IdentityPorts.*;

public final class OpportunityService {
    static final String READ="opportunity.read",CREATE="opportunity.create",UPDATE="opportunity.update",ASSIGN="opportunity.assign",
        LINK="opportunity.link",STAGE="opportunity.stage.change",OUTCOME="opportunity.outcome.change",HISTORY="opportunity.history.read",
        CUSTOMER="customer.read",LEAD="lead.read";
    private final JdbcOpportunityRepository repo;
    private final Sessions sessions;
    private final OpportunityPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public OpportunityService(JdbcOpportunityRepository repo,Sessions sessions,OpportunityPolicy policy,Idempotency receipts,Audit audit,
        IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.repo=Objects.requireNonNull(repo);this.sessions=Objects.requireNonNull(sessions);this.policy=Objects.requireNonNull(policy);
        this.receipts=Objects.requireNonNull(receipts);this.audit=Objects.requireNonNull(audit);this.cursor=Objects.requireNonNull(cursor);
        this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private final class Attempt{
        final String action;final UUID correlation=UUID.randomUUID();UUID actor;
        Attempt(String action){this.action=action;}
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"OPPORTUNITY",target,outcome,code,correlation,clock.instant(),Map.of());}
        void success(UUID id){audit.success(event("SUCCESS",id,null));}
    }
    private Access access(Attempt at){
        Principal first=sessions.current();if(first==null)throw unauthorized();
        repo.lockIdentity(first.userId());Principal current=sessions.current();
        if(!first.equals(current))throw unauthorized();at.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.approved(a.role(),cap,a.scope());}
    private void require(Access a,String cap){if(!allowed(a,cap))throw forbidden();}
    private View visible(Access a,UUID id,boolean lock){
        if(id==null)throw bad();if(!allowed(a,READ))throw missing();return repo.visible(a,id,lock);
    }

    private boolean referenceAllowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.referenceReadApproved(a.role(),cap,a.scope());}
    private void destination(Access a,UUID team,UUID owner){
        if(team==null||owner==null)throw forbidden();
        if(a.scope()==Scope.OWN&&!a.userId().equals(owner))throw forbidden();
        if(!repo.eligible(owner,team)||!policy.assigneeEligible(a.userId(),owner,team))throw missing();
    }
    private void references(Access a,UUID team,UUID owner,UUID customer,UUID lead){
        if(customer!=null&&(!referenceAllowed(a,CUSTOMER)||!repo.customerVisible(a,team,owner,customer,true)))throw missing();
        if(lead!=null){
            if(!referenceAllowed(a,LEAD))throw missing();
            var ref=repo.leadVisible(a,team,owner,lead,true).orElseThrow(OpportunityErrors::missing);
            if(customer!=null&&ref.customerId()!=null&&!customer.equals(ref.customerId()))throw missing();
        }
    }
    private View redact(Access a,View v){
        UUID c=v.customerId(),l=v.leadId();
        if(c!=null&&(!referenceAllowed(a,CUSTOMER)||!repo.customerVisible(a,v.teamId(),v.assigneeId(),c,false)))c=null;
        if(l!=null&&(!referenceAllowed(a,LEAD)||repo.leadVisible(a,v.teamId(),v.assigneeId(),l,false).isEmpty()))l=null;
        return new View(v.id(),v.title(),v.stage(),v.outcome(),v.lossReason(),v.assigneeId(),v.teamId(),c,l,
            v.estimatedValue(),v.expectedCloseDate(),v.nextAction(),v.nextActionDate(),v.version(),v.createdAt(),v.updatedAt(),v.closedAt());
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt at=new Attempt(action);try{return tx.execute(st->work.apply(at));}
        catch(RuntimeException ex){
            IdentityException safe=classifyFailure(ex);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){
                System.getLogger(OpportunityService.class.getName()).log(System.Logger.Level.ERROR,"Opportunity audit unavailable; correlation="+at.correlation);
                throw unavailable();
            }
            throw safe;
        }
    }
    private static IdentityException classifyFailure(RuntimeException ex){
        if(ex instanceof IdentityException e)return e;
        for(Throwable t=ex;t!=null;t=t.getCause())if(t instanceof SQLException sql&&Set.of("23505","23503","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");
        return unavailable();
    }
    IdentityException rejectInput(IdentityException e){
        try{return run("OPPORTUNITY_INVALID_INPUT",at->{access(at);throw e;});}catch(IdentityException safe){return safe;}
    }
    private String hash(Object v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(v)));}
        catch(java.security.NoSuchAlgorithmException ex){throw unavailable();}}
    private String binding(Access a,Object f){return "opportunity|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hash(f);}
    private Receipt receipt(int status,UUID id,long version){return new Receipt(status,json.writeValueAsString(new Mutation(id,version)));}
    private Receipt execute(Access a,String method,String route,String key,Object input,Supplier<Receipt> effect){
        return receipts.execute(new Key(a.userId(),method,route,OpportunityInput.key(key)),hash(input),clock.instant(),effect);
    }
    private void editable(View v,long version){
        OpportunityInput.version(version);if(v.version()!=version)throw conflict("VERSION_CONFLICT");
        if(v.outcome()!=Outcome.OPEN)throw conflict("STATE_CONFLICT");
    }
    public Page<View> list(Filter input){
        return run("GET /api/v1/opportunities",at->{
            Access a=access(at);require(a,READ);Filter f=OpportunityInput.filter(input);
            if(f.stage()!=null&&!policy.stageApproved(a.role(),f.stage()))throw forbidden();
            String b=binding(a,new Filter(f.q(),f.stage(),f.outcome(),f.limit(),null));var rows=repo.list(a,f,cursor.decode(b,f.cursor()));
            var items=rows.stream().limit(f.limit()).map(v->redact(a,v)).toList();
            return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public View get(UUID id){return run("GET /api/v1/opportunities/{id}",at->{Access a=access(at);return redact(a,visible(a,id,false));});}
    public Page<Movement> history(UUID id,int limit,String token){
        return run("GET /api/v1/opportunities/{id}/history",at->{
            Access a=access(at);visible(a,id,false);require(a,HISTORY);OpportunityInput.page(limit,token);
            String b=binding(a,List.of("history",id,limit));var rows=repo.history(id,cursor.decode(b,token),limit);
            var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public Receipt create(Create input,String key){
        return run("POST /api/v1/opportunities",at->{
            Access a=access(at);require(a,READ);require(a,CREATE);Create c=OpportunityInput.create(input);
            UUID owner=c.assigneeId()==null?a.userId():c.assigneeId();
            if(!a.userId().equals(owner))require(a,ASSIGN);
            UUID team=a.scope()==Scope.GLOBAL?repo.destinationTeam(owner):a.teamId();
            destination(a,team,owner);
            if(!policy.initialApproved(a.role(),c.stage(),c.data())||!policy.stageApproved(a.role(),c.stage())||!policy.dataApproved(a.role(),c.stage(),c.data()))throw forbidden();
            if(c.customerId()!=null||c.leadId()!=null){require(a,LINK);references(a,team,owner,c.customerId(),c.leadId());}
            Create normalized=new Create(c.data(),c.stage(),owner,c.customerId(),c.leadId());
            Receipt result=execute(a,"POST","/api/v1/opportunities",key,normalized,()->{
                Instant now=clock.instant();UUID id=repo.insert(new Access(a.userId(),a.authzVersion(),a.role(),a.scope(),team,a.capabilities()),normalized,owner,now);
                repo.history(id,0,null,c.stage(),null,Outcome.OPEN,null,a.userId(),now);at.success(id);return receipt(201,id,0);
            });
            UUID id=UUID.fromString(json.readTree(result.json()).get("id").asText());
            visible(a,id,true);return result;
        });
    }
    public Receipt patch(UUID id,Patch input,String key){
        return run("PATCH /api/v1/opportunities/{id}",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,UPDATE);Patch p=OpportunityInput.patch(input);
            Data d=OpportunityInput.merge(v,p);if(!policy.dataApproved(a.role(),v.stage(),d))throw forbidden();
            return execute(a,"PATCH","/api/v1/opportunities/"+id,key,p,()->{
                editable(v,p.expectedVersion());repo.patch(v,d,clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt assign(UUID id,Assign input,String key){
        return run("PUT /api/v1/opportunities/{id}/assignee",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,ASSIGN);if(a.scope()==Scope.OWN)throw forbidden();
            if(input==null||input.assigneeId()==null)throw bad();OpportunityInput.version(input.expectedVersion());
            destination(a,v.teamId(),input.assigneeId());references(a,v.teamId(),input.assigneeId(),v.customerId(),v.leadId());
            return execute(a,"PUT","/api/v1/opportunities/"+id+"/assignee",key,input,()->{
                editable(v,input.expectedVersion());if(v.assigneeId().equals(input.assigneeId()))throw conflict("STATE_CONFLICT");
                repo.assign(v,input.assigneeId(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt links(UUID id,Links input,String key){
        return run("PUT /api/v1/opportunities/{id}/links",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,LINK);if(input==null)throw bad();OpportunityInput.version(input.expectedVersion());
            references(a,v.teamId(),v.assigneeId(),input.customerId(),input.leadId());
            return execute(a,"PUT","/api/v1/opportunities/"+id+"/links",key,input,()->{
                editable(v,input.expectedVersion());repo.links(v,input.customerId(),input.leadId(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt move(UUID id,Move input,String key){
        return run("PUT /api/v1/opportunities/{id}/stage",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,STAGE);Move n=OpportunityInput.move(input);
            if(!policy.stageApproved(a.role(),n.fromStage())||!policy.stageApproved(a.role(),n.toStage())||
                !policy.transitionApproved(a.role(),n.fromStage(),n.toStage(),v.data())||!policy.dataApproved(a.role(),n.toStage(),v.data()))throw forbidden();
            return execute(a,"PUT","/api/v1/opportunities/"+id+"/stage",key,n,()->{
                editable(v,n.expectedVersion());if(!v.stage().equals(n.fromStage()))throw conflict("STATE_CONFLICT");
                Instant now=clock.instant();repo.stage(v,n.toStage(),now);repo.history(id,v.version()+1,v.stage(),n.toStage(),Outcome.OPEN,Outcome.OPEN,null,a.userId(),now);
                at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt close(UUID id,Close input,String key){
        return run("PUT /api/v1/opportunities/{id}/outcome",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,OUTCOME);Close n=OpportunityInput.close(input);
            if(!policy.stageApproved(a.role(),n.fromStage())||!policy.outcomeApproved(a.role(),n.fromStage(),n.outcome(),n.lossReason(),v.data()))throw forbidden();
            return execute(a,"PUT","/api/v1/opportunities/"+id+"/outcome",key,n,()->{
                editable(v,n.expectedVersion());if(!v.stage().equals(n.fromStage()))throw conflict("STATE_CONFLICT");
                Instant now=clock.instant();repo.close(v,n.outcome(),n.lossReason(),now);repo.history(id,v.version()+1,v.stage(),v.stage(),Outcome.OPEN,n.outcome(),n.lossReason(),a.userId(),now);
                at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
}

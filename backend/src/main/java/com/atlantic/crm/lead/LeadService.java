package com.atlantic.crm.lead;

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
import static com.atlantic.crm.lead.LeadModel.*;
import static com.atlantic.crm.lead.LeadErrors.*;
import static com.atlantic.crm.lead.JdbcLeadRepository.Access;
import static com.atlantic.crm.identity.IdentityPorts.*;

public final class LeadService {
    static final String READ="lead.read",CREATE="lead.create",UPDATE="lead.update",QUEUE="lead.queue.read",
        ASSIGN="lead.assign",CLAIM="lead.claim",CLASSIFY="lead.classify",STATE="lead.state.change",LINK="lead.customer.link",CUSTOMER="customer.read";
    private final JdbcLeadRepository repo;
    private final Sessions sessions;
    private final LeadPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public LeadService(JdbcLeadRepository repo,Sessions sessions,LeadPolicy policy,Idempotency receipts,Audit audit,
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
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"LEAD",target,outcome,code,correlation,clock.instant(),Map.of());}
        void success(UUID id){audit.success(event("SUCCESS",id,null));}
    }
    private Access access(Attempt at){
        Principal first=sessions.current();if(first==null)throw unauthorized();
        repo.lockIdentity(first.userId());Principal current=sessions.current();
        if(!first.equals(current))throw unauthorized();at.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.approved(a.role(),cap,a.scope());}
    private void require(Access a,String cap){if(!allowed(a,cap))throw forbidden();}
    private void queueAccess(Access a){
        require(a,QUEUE);if(a.teamId()==null||!policy.queueEligible(a.userId(),a.role(),a.teamId()))throw forbidden();
    }
    private View visible(Access a,UUID id,boolean lock){
        if(id==null)throw bad();if(!allowed(a,READ))throw missing();return repo.visible(a,id,lock);
    }
    private boolean customerAllowed(Access a){return a.capabilities().contains(CUSTOMER)&&policy.customerReadApproved(a.role(),a.scope());}
    private View redact(Access a,View v){
        if(v.customerId()==null||(customerAllowed(a)&&repo.customerVisible(a,v,v.customerId(),false)))return v;
        return new View(v.id(),v.name(),v.phone(),v.email(),v.interest(),v.origin(),v.state(),v.classification(),v.assigneeId(),
            v.teamId(),null,v.version(),v.createdAt(),v.updatedAt());
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt at=new Attempt(action);try{return tx.execute(st->work.apply(at));}
        catch(RuntimeException ex){
            IdentityException safe=classifyFailure(ex);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){
                System.getLogger(LeadService.class.getName()).log(System.Logger.Level.ERROR,"Lead audit unavailable; correlation="+at.correlation);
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
        try{return run("LEAD_INVALID_INPUT",at->{access(at);throw e;});}catch(IdentityException safe){return safe;}
    }
    private String hash(Object v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(v)));}
        catch(java.security.NoSuchAlgorithmException ex){throw unavailable();}}
    private String binding(Access a,Object f){return "lead|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hash(f);}
    private Receipt receipt(int status,UUID id,long version){return new Receipt(status,json.writeValueAsString(new Mutation(id,version)));}
    private Receipt execute(Access a,String method,String route,String key,Object input,Supplier<Receipt> effect){
        return receipts.execute(new Key(a.userId(),method,route,LeadInput.key(key)),hash(input),clock.instant(),effect);
    }
    private void editable(View v,long version){LeadInput.version(version);if(v.version()!=version)throw conflict("VERSION_CONFLICT");if(v.state()==State.FINISHED)throw conflict("STATE_CONFLICT");}
    public Page<View> list(Filter input){
        return run("GET /api/v1/leads",at->{
            Access a=access(at);require(a,READ);Filter f=LeadInput.filter(input);
            if(f.classification()!=null&&!policy.classificationApproved(a.role(),f.classification()))throw forbidden();
            String b=binding(a,new Filter(f.q(),f.state(),f.classification(),f.limit(),null));
            var rows=repo.list(a,f,cursor.decode(b,f.cursor()));
            var items=rows.stream().limit(f.limit()).map(v->redact(a,v)).toList();
            return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public View get(UUID id){return run("GET /api/v1/leads/{id}",at->{Access a=access(at);return redact(a,visible(a,id,false));});}
    public Page<QueueItem> queue(QueueFilter f){
        return run("GET /api/v1/leads/queue",at->{
            Access a=access(at);queueAccess(a);if(f==null)throw bad();LeadInput.page(f.limit(),f.cursor());
            String b=binding(a,List.of("queue",f.limit()));var rows=repo.queue(a,f,cursor.decode(b,f.cursor()));
            var items=rows.stream().limit(f.limit()).toList();return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public Receipt create(Create input,String key){
        return run("POST /api/v1/leads",at->{
            Access a=access(at);require(a,CREATE);queueAccess(a);Create c=LeadInput.create(input);
            Receipt r=execute(a,"POST","/api/v1/leads",key,c,()->{UUID id=repo.insert(a,c,clock.instant());at.success(id);return receipt(201,id,0);});
            UUID id=UUID.fromString(json.readTree(r.json()).get("id").asText());View v=repo.queueAction(a,id);
            if(v.assigneeId()!=null)visible(a,id,true);
            return r;
        });
    }
    public Receipt patch(UUID id,Patch input,String key){
        return run("PATCH /api/v1/leads/{id}",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,UPDATE);Patch p=LeadInput.patch(input);
            return execute(a,"PATCH","/api/v1/leads/"+id,key,p,()->{
                editable(v,p.expectedVersion());Create c=LeadInput.merge(v,p);repo.patch(v,c,clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt assign(UUID id,Assign input,String key){
        return run("PUT /api/v1/leads/{id}/assignee",at->{
            Access a=access(at);queueAccess(a);require(a,ASSIGN);require(a,READ);if(a.scope()==Scope.OWN)throw forbidden();
            if(input==null||input.assigneeId()==null||id==null)throw bad();LeadInput.version(input.expectedVersion());
            return assignment(at,a,id,input.assigneeId(),input.expectedVersion(),input,key,"assignee");
        });
    }
    public Receipt claim(UUID id,Claim input,String key){
        return run("PUT /api/v1/leads/{id}/claim",at->{
            Access a=access(at);queueAccess(a);require(a,CLAIM);require(a,READ);
            if(a.scope()!=Scope.OWN)throw forbidden();if(input==null||id==null)throw bad();LeadInput.version(input.expectedVersion());
            return assignment(at,a,id,a.userId(),input.expectedVersion(),input,key,"claim");
        });
    }
    private Receipt assignment(Attempt at,Access a,UUID id,UUID destination,long version,Object input,String key,String route){
        View v=repo.queueAction(a,id);
        if(v.assigneeId()!=null){visible(a,id,true);if(!v.assigneeId().equals(destination))throw conflict("STATE_CONFLICT");}
        if(!repo.eligible(destination,v.teamId())||!policy.assigneeEligible(a.userId(),destination,v.teamId()))throw missing();
        return execute(a,"PUT","/api/v1/leads/"+id+"/"+route,key,input,()->{
            editable(v,version);if(v.assigneeId()!=null||v.state()!=State.WAITING)throw conflict("STATE_CONFLICT");
            repo.assign(v,destination,clock.instant());at.success(id);return receipt(200,id,v.version()+1);
        });
    }
    public Receipt classify(UUID id,Classify input,String key){
        return run("PUT /api/v1/leads/{id}/classification",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,CLASSIFY);if(input==null)throw bad();LeadInput.version(input.expectedVersion());
            Classify n=new Classify(input.expectedVersion(),LeadInput.classification(input.classification()));
            if(!policy.classificationApproved(a.role(),n.classification()))throw forbidden();
            return execute(a,"PUT","/api/v1/leads/"+id+"/classification",key,n,()->{
                editable(v,n.expectedVersion());repo.classify(v,n.classification(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt state(UUID id,ChangeState input,String key){
        return run("PUT /api/v1/leads/{id}/state",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,STATE);if(input==null||input.state()==null)throw bad();LeadInput.version(input.expectedVersion());
            State from=switch(input.state()){case IN_PROGRESS->State.WAITING;case FINISHED->State.IN_PROGRESS;case WAITING->throw conflict("STATE_CONFLICT");};
            if(!policy.transitionApproved(a.role(),from,input.state()))throw forbidden();
            return execute(a,"PUT","/api/v1/leads/"+id+"/state",key,input,()->{
                editable(v,input.expectedVersion());if(v.state()!=from)throw conflict("STATE_CONFLICT");
                repo.state(v,input.state(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
    public Receipt link(UUID id,Link input,String key){
        return run("PUT /api/v1/leads/{id}/customer",at->{
            Access a=access(at);View v=visible(a,id,true);require(a,LINK);if(input==null)throw bad();LeadInput.version(input.expectedVersion());
            if(input.customerId()!=null&&(!customerAllowed(a)||!repo.customerVisible(a,v,input.customerId(),true)))throw missing();
            return execute(a,"PUT","/api/v1/leads/"+id+"/customer",key,input,()->{
                editable(v,input.expectedVersion());repo.link(v,input.customerId(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);
            });
        });
    }
}

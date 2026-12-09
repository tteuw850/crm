package com.atlantic.crm.aftersales;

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
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
import static com.atlantic.crm.aftersales.AfterSalesErrors.*;
import static com.atlantic.crm.aftersales.JdbcAfterSalesRepository.Access;

import static com.atlantic.crm.identity.IdentityPorts.*;

public final class AfterSalesService {
    static final String READ="aftersales.read",CREATE="aftersales.create",UPDATE="aftersales.update",ASSIGN="aftersales.assign",
        STATE="aftersales.state.change",TRACK="aftersales.tracking.update",HISTORY="aftersales.history.read",SALE="sale.read",CUSTOMER="customer.read";
    private final JdbcAfterSalesRepository repo;
    private final Sessions sessions;
    private final AfterSalesPolicy policy;
    private final SaleReference sales;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public AfterSalesService(JdbcAfterSalesRepository repo,Sessions sessions,AfterSalesPolicy policy,SaleReference sales,Idempotency receipts,Audit audit,
        IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.repo=Objects.requireNonNull(repo);this.sessions=Objects.requireNonNull(sessions);this.policy=Objects.requireNonNull(policy);this.sales=Objects.requireNonNull(sales);
        this.receipts=Objects.requireNonNull(receipts);this.audit=Objects.requireNonNull(audit);this.cursor=Objects.requireNonNull(cursor);
        this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private final class Attempt{
        final String action;final UUID correlation=UUID.randomUUID();UUID actor;
        Attempt(String action){this.action=action;}
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"AFTERSALES",target,outcome,code,correlation,clock.instant(),Map.of());}
        void success(UUID id){audit.success(event("SUCCESS",id,null));}
    }
    private Access access(Attempt at){
        Principal first=sessions.current();if(first==null)throw unauthorized();
        repo.lockIdentity(first.userId());Principal current=sessions.current();
        if(!first.equals(current))throw unauthorized();at.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.approved(a.role(),cap,a.scope());}
    private void require(Access a,String cap){if(!allowed(a,cap))throw forbidden();}
    private boolean referenceAllowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.referenceReadApproved(a.role(),cap,a.scope());}
    private boolean references(Access a,UUID sale,UUID customer,UUID owner,UUID team,String order,boolean lock){
        if(!referenceAllowed(a,SALE)||!referenceAllowed(a,CUSTOMER))return false;
        if(!repo.customerVisible(a,customer,team,owner,lock))return false;
        return sales.confirmed(new SaleReference.Query(a.userId(),a.role(),a.scope(),a.teamId(),sale,customer,owner,team,order),lock);
    }
    private boolean references(Access a,View v,boolean lock){return references(a,v.saleId(),v.customerId(),v.ownerId(),v.teamId(),v.orderReference(),lock);}
    private View visible(Access a,UUID id,boolean lock){
        if(id==null)throw bad();if(!allowed(a,READ))throw missing();View v=repo.visible(a,id,lock);if(!references(a,v,lock))throw missing();return v;
    }
    private void destination(Access a,UUID user,UUID team){
        if(user==null||team==null)throw forbidden();if(!repo.eligible(user,team)||!policy.assigneeEligible(a.userId(),user,team))throw missing();
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt at=new Attempt(action);try{return tx.execute(st->work.apply(at));}
        catch(RuntimeException ex){
            IdentityException safe=classifyFailure(ex);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){System.getLogger(AfterSalesService.class.getName()).log(System.Logger.Level.ERROR,"AfterSales audit unavailable; correlation="+at.correlation);throw unavailable();}
            throw safe;
        }
    }
    private static IdentityException classifyFailure(RuntimeException ex){
        if(ex instanceof IdentityException e)return e;
        for(Throwable t=ex;t!=null;t=t.getCause())if(t instanceof SQLException sql&&Set.of("23505","23503","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");return unavailable();
    }
    IdentityException rejectInput(IdentityException e){try{return run("AFTERSALES_INVALID_INPUT",at->{access(at);throw e;});}catch(IdentityException safe){return safe;}}
    private String hash(Object v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(v)));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
    private String binding(Access a,Object f){return "aftersales|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hash(f);}
    private Receipt receipt(int status,View v){return new Receipt(status,json.writeValueAsString(new Mutation(v.id(),v.version())));}
    private Receipt execute(Access a,String method,String route,String key,Object input,Supplier<Receipt> effect){return receipts.execute(new Key(a.userId(),method,route,AfterSalesInput.key(key)),hash(input),clock.instant(),effect);}
    private void version(View v,long expected){if(v.version()!=expected)throw conflict("VERSION_CONFLICT");}
    private Receipt finish(Access a,Attempt at,UUID id,String action,State previous,int status,Instant now){
        View updated=visible(a,id,true);repo.history(updated,action,previous,a.userId(),now);at.success(id);return receipt(status,updated);
    }
    public Page<View> list(Filter input){
        return run("GET /api/v1/aftersales",at->{Access a=access(at);require(a,READ);Filter f=AfterSalesInput.filter(input);
            if(!referenceAllowed(a,SALE)||!referenceAllowed(a,CUSTOMER))throw forbidden();
            String b=binding(a,new Filter(f.q(),f.state(),f.responsibleId(),f.limit(),null));UUID after=cursor.decode(b,f.cursor());
            List<View> items=new ArrayList<>();int scanned=0;
            // Filter current reference authorization before returning page; never expose invisible IDs in cursors.
            while(items.size()<=f.limit()){
                var rows=repo.list(a,f,after,100);if(rows.isEmpty())break;
                for(View v:rows){if(++scanned>10000)throw unavailable();if(references(a,v,false))items.add(v);if(items.size()>f.limit())break;}
                if(rows.size()<100||items.size()>f.limit())break;after=rows.getLast().id();
            }
            boolean more=items.size()>f.limit();if(more)items.removeLast();return new Page<>(items,more?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public View get(UUID id){return run("GET /api/v1/aftersales/{id}",at->{Access a=access(at);return visible(a,id,false);});}
    public Receipt create(Create input,String key){
        return run("POST /api/v1/aftersales",at->{Access a=access(at);require(a,READ);require(a,CREATE);Create c=AfterSalesInput.create(input);
            UUID owner=c.ownerId()==null?a.userId():c.ownerId(),responsible=c.responsibleId()==null?owner:c.responsibleId();
            if(a.scope()==Scope.OWN&&!owner.equals(a.userId()))throw forbidden();
            if(!owner.equals(a.userId())||!responsible.equals(a.userId()))require(a,ASSIGN);
            UUID team=a.scope()==Scope.GLOBAL?repo.destinationTeam(owner):a.teamId();
            destination(a,owner,team);destination(a,responsible,team);
            if(!references(a,c.saleId(),c.customerId(),owner,team,c.orderReference(),true))throw missing();
            Create normalized=new Create(c.saleId(),c.customerId(),owner,responsible,c.orderReference(),c.title());if(!policy.creationApproved(a.role(),normalized))throw forbidden();
            Receipt r=execute(a,"POST","/api/v1/aftersales",key,normalized,()->{Instant now=clock.instant();UUID id=repo.insert(new Access(a.userId(),a.authzVersion(),a.role(),a.scope(),team,a.capabilities()),normalized,now);return finish(a,at,id,"CREATE",null,201,now);});
            visible(a,UUID.fromString(json.readTree(r.json()).get("id").asText()),true);return r;
        });
    }
    public Receipt patch(UUID id,Patch input,String key){
        return run("PATCH /api/v1/aftersales/{id}",at->{Access a=access(at);View v=visible(a,id,true);require(a,UPDATE);Patch p=AfterSalesInput.patch(input);
            if(!policy.editApproved(a.role(),v,p.title()))throw forbidden();
            return execute(a,"PATCH","/api/v1/aftersales/"+id,key,p,()->{version(v,p.expectedVersion());Instant now=clock.instant();repo.patch(v,p.title(),now);return finish(a,at,id,"UPDATE",v.state(),200,now);});
        });
    }
    public Receipt state(UUID id,ChangeState input,String key){
        return run("PUT /api/v1/aftersales/{id}/state",at->{Access a=access(at);View v=visible(a,id,true);require(a,STATE);ChangeState c=AfterSalesInput.change(input);
            if(!policy.transitionApproved(a.role(),v,c.toState()))throw forbidden();
            return execute(a,"PUT","/api/v1/aftersales/"+id+"/state",key,c,()->{version(v,c.expectedVersion());if(v.state()!=c.fromState()||!policy.transitionEffectApproved(a.role(),v,c.toState()))throw conflict("STATE_CONFLICT");Instant now=clock.instant();repo.state(v,c.toState(),now);return finish(a,at,id,"STATE",v.state(),200,now);});
        });
    }
    public Receipt assign(UUID id,Assign input,String key){
        return run("PUT /api/v1/aftersales/{id}/responsible",at->{Access a=access(at);View v=visible(a,id,true);require(a,ASSIGN);Assign n=AfterSalesInput.assign(input);
            destination(a,n.responsibleId(),v.teamId());if(!policy.assignmentApproved(a.role(),v,n.responsibleId()))throw forbidden();
            return execute(a,"PUT","/api/v1/aftersales/"+id+"/responsible",key,n,()->{version(v,n.expectedVersion());Instant now=clock.instant();repo.assign(v,n.responsibleId(),now);return finish(a,at,id,"ASSIGN",v.state(),200,now);});
        });
    }
    public Receipt track(UUID id,Track input,String key){
        return run("PUT /api/v1/aftersales/{id}/tracking",at->{Access a=access(at);View v=visible(a,id,true);require(a,TRACK);Track n=AfterSalesInput.track(input);
            if(v.orderReference()==null&&(n.tracking().carrier()!=null||n.tracking().trackingCode()!=null||n.tracking().trackingStatus()!=null))throw conflict("ORDER_REQUIRED");
            if(!policy.trackingApproved(a.role(),v,n.tracking()))throw forbidden();
            return execute(a,"PUT","/api/v1/aftersales/"+id+"/tracking",key,n,()->{version(v,n.expectedVersion());Instant now=clock.instant();repo.track(v,n.tracking(),now);return finish(a,at,id,"TRACK",v.state(),200,now);});
        });
    }
    public Page<History> history(UUID id,int limit,String token){
        return run("GET /api/v1/aftersales/{id}/history",at->{Access a=access(at);visible(a,id,false);require(a,HISTORY);AfterSalesInput.page(limit,token);
            String b=binding(a,List.of("history",id,limit));var rows=repo.history(id,cursor.decode(b,token),limit);var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);
        });
    }
}

package com.atlantic.crm.campaign;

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
import static com.atlantic.crm.campaign.CampaignModel.*;
import static com.atlantic.crm.campaign.CampaignErrors.*;
import static com.atlantic.crm.campaign.JdbcCampaignRepository.Access;
import static com.atlantic.crm.identity.IdentityPorts.*;

public final class CampaignService {
    static final String READ="campaign.read",CREATE="campaign.create",UPDATE="campaign.update",ASSIGN="campaign.assign",
        LINK="campaign.lead.link",LEADS="campaign.lead.read",CONVERSION="campaign.conversion.read",LEAD="lead.read",OPPORTUNITY="opportunity.read";
    private final JdbcCampaignRepository repo;
    private final Sessions sessions;
    private final CampaignPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public CampaignService(JdbcCampaignRepository repo,Sessions sessions,CampaignPolicy policy,Idempotency receipts,Audit audit,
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
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"CAMPAIGN",target,outcome,code,correlation,clock.instant(),Map.of());}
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

    private void reference(Access a,String capability){
        if(!a.capabilities().contains(capability)||!policy.referenceReadApproved(a.role(),capability,a.scope()))throw forbidden();
    }
    private void destination(Access a,UUID owner){
        if(a.teamId()==null||owner==null)throw forbidden();
        if(a.scope()==Scope.OWN&&!a.userId().equals(owner))throw forbidden();
        if(!repo.eligible(owner,a.teamId())||!policy.assigneeEligible(a.userId(),owner,a.teamId()))throw missing();
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt at=new Attempt(action);try{return tx.execute(st->work.apply(at));}
        catch(RuntimeException ex){
            IdentityException safe=classifyFailure(ex);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){System.getLogger(CampaignService.class.getName()).log(System.Logger.Level.ERROR,"Campaign audit unavailable; correlation="+at.correlation);throw unavailable();}
            throw safe;
        }
    }
    private static IdentityException classifyFailure(RuntimeException ex){
        if(ex instanceof IdentityException e)return e;
        for(Throwable t=ex;t!=null;t=t.getCause())if(t instanceof SQLException sql&&Set.of("23505","23503","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");
        return unavailable();
    }
    IdentityException rejectInput(IdentityException e){try{return run("CAMPAIGN_INVALID_INPUT",at->{access(at);throw e;});}catch(IdentityException safe){return safe;}}
    private String hash(Object v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(v)));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
    private String binding(Access a,Object f){return "campaign|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hash(f);}
    private Receipt receipt(int status,UUID id,long version){return new Receipt(status,json.writeValueAsString(new Mutation(id,version)));}
    private Receipt execute(Access a,String method,String route,String key,Object input,Supplier<Receipt> effect){return receipts.execute(new Key(a.userId(),method,route,CampaignInput.key(key)),hash(input),clock.instant(),effect);}
    private void version(View v,long expected){if(v.version()!=expected)throw conflict("VERSION_CONFLICT");}
    public Page<View> list(Filter input){
        return run("GET /api/v1/campaigns",at->{Access a=access(at);require(a,READ);Filter f=CampaignInput.filter(input);
            if(!policy.filterApproved(a.role(),f.channel(),f.status()))throw forbidden();
            String b=binding(a,new Filter(f.q(),f.channel(),f.status(),f.activeOn(),f.limit(),null));var rows=repo.list(a,f,cursor.decode(b,f.cursor()));
            var items=rows.stream().limit(f.limit()).toList();return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public View get(UUID id){return run("GET /api/v1/campaigns/{id}",at->{Access a=access(at);return visible(a,id,false);});}
    public Receipt create(Create input,String key){
        return run("POST /api/v1/campaigns",at->{Access a=access(at);require(a,READ);require(a,CREATE);Create c=CampaignInput.create(input);
            UUID owner=c.assigneeId()==null?a.userId():c.assigneeId();if(!a.userId().equals(owner))require(a,ASSIGN);
            destination(a,owner);if(!policy.creationApproved(a.role(),c.data()))throw forbidden();Create normalized=new Create(c.data(),owner);
            Receipt r=execute(a,"POST","/api/v1/campaigns",key,normalized,()->{UUID id=repo.insert(a,normalized,owner,clock.instant());at.success(id);return receipt(201,id,0);});
            visible(a,UUID.fromString(json.readTree(r.json()).get("id").asText()),true);return r;
        });
    }
    public Receipt patch(UUID id,Patch input,String key){
        return run("PATCH /api/v1/campaigns/{id}",at->{Access a=access(at);View v=visible(a,id,true);require(a,UPDATE);Patch p=CampaignInput.patch(input);
            if(!policy.updateApproved(a.role(),v.data(),p.data()))throw forbidden();
            return execute(a,"PATCH","/api/v1/campaigns/"+id,key,p,()->{version(v,p.expectedVersion());repo.patch(v,p.data(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);});
        });
    }
    public Receipt link(UUID id,UUID lead,Link input,String key){
        return run("PUT /api/v1/campaigns/{id}/leads/{leadId}",at->{Access a=access(at);View v=visible(a,id,true);require(a,LINK);reference(a,LEAD);
            Link n=CampaignInput.link(input);if(lead==null)throw bad();if(!repo.leadVisible(a,v,lead,true))throw missing();
            if(!policy.attributionApproved(a.role(),v,lead,n.origin()))throw forbidden();
            return execute(a,"PUT","/api/v1/campaigns/"+id+"/leads/"+lead,key,n,()->{version(v,n.expectedVersion());repo.link(v,lead,n.origin(),a.userId(),clock.instant());at.success(id);return receipt(200,id,v.version()+1);});
        });
    }
    public Page<Attribution> leads(UUID id,int limit,String token){
        return run("GET /api/v1/campaigns/{id}/leads",at->{Access a=access(at);View v=visible(a,id,false);require(a,LEADS);reference(a,LEAD);CampaignInput.page(limit,token);
            String b=binding(a,List.of("leads",id,limit));var rows=repo.leads(a,v,cursor.decode(b,token),limit);var items=rows.stream().limit(limit).toList();
            return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public Conversions conversions(UUID id){
        return run("GET /api/v1/campaigns/{id}/conversions",at->{Access a=access(at);View v=visible(a,id,false);require(a,CONVERSION);reference(a,LEAD);reference(a,OPPORTUNITY);
            if(!policy.conversionDefinitionApproved(a.role(),v))throw forbidden();return repo.conversions(a,v);
        });
    }
}

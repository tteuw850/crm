package com.atlantic.crm.proposal;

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
import static com.atlantic.crm.proposal.ProposalModel.*;
import static com.atlantic.crm.proposal.ProposalErrors.*;
import static com.atlantic.crm.proposal.JdbcProposalRepository.Access;
import static com.atlantic.crm.proposal.JdbcProposalRepository.Header;
import static com.atlantic.crm.identity.IdentityPorts.*;

public final class ProposalService {
    static final String READ="proposal.read",CREATE="proposal.create",ASSIGN="proposal.assign",REVISE="proposal.revise",
        STATE="proposal.state.change",ACCEPT="proposal.accept",HISTORY="proposal.history.read",CUSTOMER="customer.read",OPPORTUNITY="opportunity.read";
    private final JdbcProposalRepository repo;
    private final Sessions sessions;
    private final ProposalPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public ProposalService(JdbcProposalRepository repo,Sessions sessions,ProposalPolicy policy,Idempotency receipts,Audit audit,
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
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"PROPOSAL",target,outcome,code,correlation,clock.instant(),Map.of());}
        void success(UUID id){audit.success(event("SUCCESS",id,null));}
    }
    private Access access(Attempt at){
        Principal first=sessions.current();if(first==null)throw unauthorized();
        repo.lockIdentity(first.userId());Principal current=sessions.current();
        if(!first.equals(current))throw unauthorized();at.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.approved(a.role(),cap,a.scope());}
    private void require(Access a,String cap){if(!allowed(a,cap))throw forbidden();}
    private Header visible(Access a,UUID id,boolean lock){
        if(id==null)throw bad();if(!allowed(a,READ))throw missing();return repo.visible(a,id,lock);
    }
    private boolean referenceAllowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.referenceReadApproved(a.role(),cap,a.scope());}
    private void destination(Access a,UUID team,UUID owner){
        if(team==null||owner==null)throw forbidden();if(a.scope()==Scope.OWN&&!a.userId().equals(owner))throw forbidden();
        if(!repo.eligible(owner,team)||!policy.assigneeEligible(a.userId(),owner,team))throw missing();
    }
    private void references(Access a,UUID team,UUID owner,UUID customer,UUID opportunity){
        if(customer!=null&&(!referenceAllowed(a,CUSTOMER)||!repo.customerVisible(a,team,owner,customer,true)))throw missing();
        if(opportunity!=null){
            if(!referenceAllowed(a,OPPORTUNITY))throw missing();
            var ref=repo.opportunityVisible(a,team,owner,opportunity,true).orElseThrow(ProposalErrors::missing);
            if(customer!=null&&ref.customerId()!=null&&!customer.equals(ref.customerId()))throw missing();
        }
    }
    private void references(Access a,Header h){references(a,h.teamId(),h.assigneeId(),h.customerId(),h.opportunityId());}
    private View view(Access a,Header h){
        UUID c=h.customerId(),o=h.opportunityId();
        if(c!=null&&(!referenceAllowed(a,CUSTOMER)||!repo.customerVisible(a,h.teamId(),h.assigneeId(),c,false)))c=null;
        if(o!=null&&(!referenceAllowed(a,OPPORTUNITY)||repo.opportunityVisible(a,h.teamId(),h.assigneeId(),o,false).isEmpty()))o=null;
        return new View(h.id(),h.assigneeId(),h.teamId(),c,o,h.state(),h.version(),repo.revision(h.id(),h.revision()),
            h.sentRevision(),h.sentAt(),h.acceptedRevision(),h.acceptedAt(),h.acceptedBy(),h.createdAt(),h.updatedAt());
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt at=new Attempt(action);try{return tx.execute(st->work.apply(at));}
        catch(RuntimeException ex){
            IdentityException safe=classifyFailure(ex);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){
                System.getLogger(ProposalService.class.getName()).log(System.Logger.Level.ERROR,"Proposal audit unavailable; correlation="+at.correlation);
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
        try{return run("PROPOSAL_INVALID_INPUT",at->{access(at);throw e;});}catch(IdentityException safe){return safe;}
    }
    private String hash(Object v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(v)));}
        catch(java.security.NoSuchAlgorithmException ex){throw unavailable();}}
    private String binding(Access a,Object f){return "proposal|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hash(f);}
    private Receipt receipt(int status,UUID id,long version,int revision){return new Receipt(status,json.writeValueAsString(new Mutation(id,version,revision)));}
    private Receipt execute(Access a,String method,String route,String key,Object input,Supplier<Receipt> effect){
        return receipts.execute(new Key(a.userId(),method,route,ProposalInput.key(key)),hash(input),clock.instant(),effect);
    }
    private static void current(Header h,long version,int revision){
        ProposalInput.version(version);ProposalInput.revision(revision);
        if(h.version()!=version||h.revision()!=revision)throw conflict("VERSION_CONFLICT");
        if(h.state()==State.ACCEPTED||h.state()==State.REJECTED)throw conflict("STATE_CONFLICT");
    }
    public Page<View> list(Filter input){
        return run("GET /api/v1/proposals",at->{
            Access a=access(at);require(a,READ);Filter f=ProposalInput.filter(input);
            String b=binding(a,new Filter(f.q(),f.state(),f.assigneeId(),f.limit(),null));
            var rows=repo.list(a,f,cursor.decode(b,f.cursor()));var items=rows.stream().limit(f.limit()).map(h->view(a,h)).toList();
            return new Page<>(items,rows.size()>f.limit()?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public View get(UUID id){return run("GET /api/v1/proposals/{id}",at->{Access a=access(at);return view(a,visible(a,id,false));});}
    public Revision revision(UUID id,int revision){
        return run("GET /api/v1/proposals/{id}/revisions/{revision}",at->{
            Access a=access(at);visible(a,id,false);require(a,HISTORY);ProposalInput.revision(revision);return repo.revision(id,revision);
        });
    }
    public Page<History> history(UUID id,int limit,String token){
        return run("GET /api/v1/proposals/{id}/history",at->{
            Access a=access(at);visible(a,id,false);require(a,HISTORY);ProposalInput.page(limit,token);
            String b=binding(a,List.of("history",id,limit));var rows=repo.history(id,cursor.decode(b,token),limit);
            var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);
        });
    }
    public Receipt create(Create input,String key){
        return run("POST /api/v1/proposals",at->{
            Access a=access(at);require(a,READ);require(a,CREATE);Create c=ProposalInput.create(input);Calculated d=ProposalInput.calculate(c.terms());
            UUID owner=c.assigneeId()==null?a.userId():c.assigneeId();if(!owner.equals(a.userId()))require(a,ASSIGN);
            destination(a,a.teamId(),owner);references(a,a.teamId(),owner,c.customerId(),c.opportunityId());
            Instant now=clock.instant();
            if(!policy.creationApproved(a.role(),c.customerId(),c.opportunityId(),d,now)||!policy.priceApproved(a.role(),d,now))throw forbidden();
            Create normalized=new Create(c.terms(),owner,c.customerId(),c.opportunityId());
            Receipt r=execute(a,"POST","/api/v1/proposals",key,normalized,()->{
                UUID id=repo.insert(a,owner,normalized,d,now);at.success(id);return receipt(201,id,0,1);
            });
            Header h=visible(a,UUID.fromString(json.readTree(r.json()).get("id").asText()),true);references(a,h);return r;
        });
    }
    public Receipt revise(UUID id,Revise input,String key){
        return run("POST /api/v1/proposals/{id}/revisions",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,REVISE);references(a,h);Revise n=ProposalInput.revise(input);
            Calculated d=ProposalInput.calculate(n.terms());Instant now=clock.instant();
            if(!policy.revisionApproved(a.role(),n.fromState(),d,now)||!policy.priceApproved(a.role(),d,now))throw forbidden();
            return execute(a,"POST","/api/v1/proposals/"+id+"/revisions",key,n,()->{
                current(h,n.expectedVersion(),n.expectedRevision());if(h.state()!=n.fromState())throw conflict("STATE_CONFLICT");
                repo.revise(h,d,a.userId(),now);at.success(id);return receipt(201,id,h.version()+1,h.revision()+1);
            });
        });
    }
    public Receipt state(UUID id,ChangeState input,String key){
        return run("PUT /api/v1/proposals/{id}/state",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,STATE);references(a,h);ChangeState n=ProposalInput.change(input);
            if(n.expectedRevision()>h.revision())throw conflict("VERSION_CONFLICT");
            Calculated d=repo.revision(id,n.expectedRevision()).terms();Instant now=clock.instant();
            if(!policy.transitionApproved(a.role(),n.fromState(),n.toState(),d,now)||!policy.priceApproved(a.role(),d,now))throw forbidden();
            return execute(a,"PUT","/api/v1/proposals/"+id+"/state",key,n,()->{
                current(h,n.expectedVersion(),n.expectedRevision());if(h.state()!=n.fromState())throw conflict("STATE_CONFLICT");
                repo.state(h,n.toState(),a.userId(),now);at.success(id);return receipt(200,id,h.version()+1,h.revision());
            });
        });
    }
    public Receipt accept(UUID id,Accept input,String key){
        return run("PUT /api/v1/proposals/{id}/acceptance",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,ACCEPT);references(a,h);Accept n=ProposalInput.accept(input);
            if(h.revision()!=n.expectedRevision()||!Objects.equals(h.sentRevision(),n.expectedRevision())||h.sentAt()==null||
                (h.state()!=State.WAITING&&h.state()!=State.ACCEPTED))throw conflict("STATE_CONFLICT");
            Calculated d=repo.revision(id,n.expectedRevision()).terms();Instant now=clock.instant();
            if(!policy.acceptanceApproved(a.role(),d,h.sentAt(),now)||!policy.priceApproved(a.role(),d,now))throw forbidden();
            return execute(a,"PUT","/api/v1/proposals/"+id+"/acceptance",key,n,()->{
                current(h,n.expectedVersion(),n.expectedRevision());if(h.state()!=State.WAITING)throw conflict("STATE_CONFLICT");
                repo.accept(h,a.userId(),now);at.success(id);return receipt(200,id,h.version()+1,h.revision());
            });
        });
    }
}

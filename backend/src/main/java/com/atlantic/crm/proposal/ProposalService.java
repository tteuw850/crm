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
    static final String DOCUMENT="proposal.document.read",SIMULATE="proposal.send.fake";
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
    private Calculated calculate(Terms terms,Instant now){
        if(policy.approvedCommercialRules()){
            if(terms.payment()==null)throw bad();
            if(terms.validUntil()==null)terms=new Terms(terms.title(),policy.defaultValidity(now),terms.items(),terms.discount(),terms.payment());
        }
        return ProposalInput.calculate(terms);
    }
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
    /** Caller A210 owns transaction and audit; origin is captured from session at queue or persisted origin at worker.
     * Revalidate current identity, proposal, policy and exact document. No session impersonation. */
    View authorizeOutboxRevision(Principal origin,com.atlantic.crm.message.ProposalDocumentRef ref,UUID team){
        if(origin==null||ref==null||team==null)throw forbidden();
        repo.lockIdentity(origin.userId());Access a=repo.access(origin.userId(),origin.authzVersion());
        Header h=visible(a,ref.proposalId(),true);require(a,HISTORY);require(a,DOCUMENT);require(a,SIMULATE);references(a,h);
        if(!team.equals(h.teamId())||(!policy.approvedCommercialRules()||a.scope()==Scope.OWN)&&!origin.userId().equals(h.assigneeId())||policy.approvedCommercialRules()&&h.customerId()==null)throw forbidden();
        current(h,ref.expectedVersion(),ref.revision());
        Revision snapshot=repo.revision(h.id(),ref.revision());Instant now=clock.instant();
        if(!policy.downloadApproved(a.role(),a.scope(),snapshot)||!policy.simulationApproved(a.role(),a.scope(),h.state(),snapshot,now)||!policy.approvedCommercialRules()&&!policy.priceApproved(a.role(),snapshot.terms(),now))throw forbidden();
        if(!ProposalPdf.digest(repo.document(h.id(),snapshot)).equals(ref.sha256()))throw conflict("DOCUMENT_REFERENCE_CONFLICT");
        return view(a,h);
    }
    public byte[] document(UUID id,int revision){
        return run("PROPOSAL_DOCUMENT_READ",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,HISTORY);require(a,DOCUMENT);references(a,h);
            ProposalInput.revision(revision);Revision snapshot=repo.revision(id,revision);
            if(!policy.downloadApproved(a.role(),a.scope(),snapshot))throw forbidden();
            byte[] bytes=repo.document(id,snapshot);at.success(id);return bytes;
        });
    }
    public Receipt simulate(UUID id,Simulate input,String key){
        return run("PROPOSAL_FAKE_SIMULATE",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,HISTORY);require(a,DOCUMENT);require(a,SIMULATE);references(a,h);
            if(policy.approvedCommercialRules())throw forbidden();
            if(input==null)throw bad();ProposalInput.version(input.expectedVersion());ProposalInput.revision(input.expectedRevision());
            Revision snapshot=repo.revision(id,input.expectedRevision());Instant now=clock.instant();
            if(!policy.downloadApproved(a.role(),a.scope(),snapshot)||!policy.simulationApproved(a.role(),a.scope(),h.state(),snapshot,now)||!policy.approvedCommercialRules()&&!policy.priceApproved(a.role(),snapshot.terms(),now))throw forbidden();
            return execute(a,"POST","/api/v1/proposals/"+id+"/simulations",key,input,()->{
                current(h,input.expectedVersion(),input.expectedRevision());
                byte[] bytes=repo.document(id,snapshot);
                String digest;try{digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(java.security.NoSuchAlgorithmException ex){throw unavailable();}
                Simulation result=repo.simulate(h,a.userId(),digest,now);at.success(id);
                return new Receipt(201,json.writeValueAsString(result));
            });
        });
    }
    public Page<Simulation> simulations(UUID id,int limit,String token){
        return run("PROPOSAL_FAKE_HISTORY",at->{
            Access a=access(at);Header h=visible(a,id,false);require(a,HISTORY);require(a,SIMULATE);references(a,h);ProposalInput.page(limit,token);
            String b=binding(a,List.of("simulations",id,limit));var rows=repo.simulations(id,cursor.decode(b,token),limit);
            var items=rows.stream().limit(limit).toList();return new Page<>(items,rows.size()>limit?cursor.encode(b,items.getLast().id()):null);
        });
    }

    private void sendAccess(Access a,Header h){
        if(!policy.approvedCommercialRules()||"MASTER".equals(a.role())||!a.capabilities().containsAll(Set.of("channel.read","conversation.read","message.read","message.send","attachment.create","attachment.read")))throw forbidden();
        require(a,HISTORY);require(a,DOCUMENT);require(a,SIMULATE);references(a,h);
        if(h.customerId()==null)throw bad();
    }
    private void sendSnapshot(Access a,Header h,Revision snapshot,Instant now){
        if(!policy.downloadApproved(a.role(),a.scope(),snapshot)||!policy.simulationApproved(a.role(),a.scope(),h.state(),snapshot,now))throw forbidden();
    }
    public Page<Destination> destinations(UUID id,String token,ProposalDispatchSupport support){
        return run("PROPOSAL_FAKE_DESTINATIONS",at->{
            Access a=access(at);Header h=visible(a,id,true);sendAccess(a,h);
            if(support==null)throw unavailable();
            Revision snapshot=repo.revision(id,h.revision());sendSnapshot(a,h,snapshot,clock.instant());
            ProposalInput.page(100,token);
            String b=binding(a,List.of("destinations",id,h.version()));var candidates=repo.destinationCandidates(h,a.userId(),cursor.decode(b,token));
            List<Destination> items=new ArrayList<>();
            for(Destination d:candidates.stream().limit(100).toList()){
                try{
                    var c=support.outbox().authorizeProposalConversation(d.conversationId(),d.episodeId());
                    if(h.customerId().equals(c.contactId())&&h.teamId().equals(c.teamId())&&a.userId().equals(c.assigneeId()))items.add(d);
                }catch(IdentityException e){if(e.status()!=403&&e.status()!=404)throw e;}
            }
            return new Page<>(items,candidates.size()>100?cursor.encode(b,candidates.get(99).conversationId()):null);
        });
    }
    public Receipt dispatch(UUID id,Send input,String key,ProposalDispatchSupport support){
        return run("PROPOSAL_FAKE_DISPATCH",at->{
            Access a=access(at);Header h=visible(a,id,true);sendAccess(a,h);
            Send send=ProposalInput.send(input);String k=ProposalInput.key(key),commandHash=hash(send);
            if(support==null)throw unavailable();
            current(h,send.expectedVersion(),send.expectedRevision());
            Revision snapshot=repo.revision(id,h.revision());Instant now=clock.instant();sendSnapshot(a,h,snapshot,now);
            var c=support.outbox().authorizeProposalConversation(send.conversationId(),send.episodeId());
            if(!h.customerId().equals(c.contactId())||!h.teamId().equals(c.teamId())||!a.userId().equals(c.assigneeId()))throw forbidden();
            // Persisted dispatch key survives expiry of the generic idempotency receipt.
            var existing=repo.dispatchByKey(id,a.userId(),k,commandHash);
            if(existing.isPresent()){
                var d=existing.get();
                // Reauthorize the actual attachment on every replay, not only the conversation.
                if(!ProposalPdf.digest(repo.document(id,snapshot)).equals(d.documentSha256()))throw conflict("DOCUMENT_REFERENCE_CONFLICT");
                var attachmentId=repo.dispatchAttachment(d.id());
                support.attachments().verifyOutboxDocument(sessions.current(),d.conversationId(),attachmentId,d.messageId(),d.documentSha256());
                return new Receipt(202,json.writeValueAsString(new DispatchQueued(d.id(),d.proposalId(),d.revision(),d.messageId())));
            }
            return execute(a,"POST","/api/v1/proposals/"+id+"/dispatches",k,send,()->{
                var prior=repo.latestDispatch(id,h.revision());
                if(prior.isEmpty()){
                    if(send.intentionalResend())throw conflict("RESEND_PREVIOUS_REQUIRED");
                }else{
                    Dispatch p=prior.get();
                    if(!send.intentionalResend()||!p.id().equals(send.previousSendId())||!p.conversationId().equals(send.conversationId())||
                        !Set.of("DONE","DEAD").contains(p.state()))throw conflict("RESEND_NOT_ELIGIBLE");
                }
                byte[] bytes=repo.document(id,snapshot);String digest=ProposalPdf.digest(bytes);
                var attachment=support.attachments().storeInternalPdf(c.id(),"proposal-"+id+"-r"+h.revision()+".pdf",bytes,at.correlation);
                if(!digest.equals(attachment.sha256()))throw unavailable();
                var ref=new com.atlantic.crm.message.ProposalDocumentRef(id,h.version(),h.revision(),attachment.id(),digest);
                // Namespace the nested queue key to the exact outer operation. All effects share this transaction.
                var queued=support.outbox().enqueueProposalDocumentInTransaction(c.id(),c.episodeId(),ref,hash(List.of("proposal-dispatch",id,a.userId(),k)),at.correlation);
                UUID message=json.readValue(queued.json(),com.atlantic.crm.message.FakeMessageOutbox.Queued.class).messageId();
                UUID dispatch=UUID.randomUUID();repo.addDispatch(dispatch,h,send,message,attachment.id(),digest,a.userId(),k,commandHash,now);
                audit.success(new Event(a.userId(),send.intentionalResend()?"PROPOSAL_FAKE_RESEND":"PROPOSAL_FAKE_DISPATCH",
                    "PROPOSAL",id,"SUCCESS",null,at.correlation,now,Map.of("reason","SIMULACAO revision="+h.revision()+" dispatch="+dispatch)));
                return new Receipt(202,json.writeValueAsString(new DispatchQueued(dispatch,id,h.revision(),message)));
            });
        });
    }
    public Page<Dispatch> dispatches(UUID id,int limit,String token,ProposalDispatchSupport support){
        return run("PROPOSAL_FAKE_DISPATCH_HISTORY",at->{
            Access a=access(at);Header h=visible(a,id,false);require(a,HISTORY);require(a,SIMULATE);references(a,h);
            if(support==null||!policy.approvedCommercialRules())throw unavailable();
            ProposalInput.page(limit,token);String b=binding(a,List.of("dispatches",id,limit));
            var rows=repo.dispatches(id,cursor.decode(b,token),limit);
            // Send details require current attendance visibility; no cross-carrier metadata leakage.
            List<Dispatch> items=new ArrayList<>();
            for(Dispatch d:rows.stream().limit(limit).toList()){
                if(!a.userId().equals(d.actorId()))continue;
                try{support.outbox().authorizeProposalHistory(d.conversationId());support.attachments().authorizePrivateHistory(d.conversationId(),repo.dispatchAttachment(d.id()));items.add(d);}
                catch(IdentityException e){if(e.status()!=403&&e.status()!=404)throw e;}
            }
            return new Page<>(items,rows.size()>limit?cursor.encode(b,rows.get(limit-1).id()):null);
        });
    }

    public Receipt create(Create input,String key){
        return run("POST /api/v1/proposals",at->{
            Access a=access(at);require(a,READ);require(a,CREATE);Create c=ProposalInput.create(input);Instant now=clock.instant();Calculated d=calculate(c.terms(),now);
            UUID owner=c.assigneeId()==null?a.userId():c.assigneeId();if(!owner.equals(a.userId()))require(a,ASSIGN);
            UUID team=policy.approvedCommercialRules()?repo.initialTeam(a,owner):a.teamId();destination(a,team,owner);references(a,team,owner,c.customerId(),c.opportunityId());
            if(!policy.creationApproved(a.role(),c.customerId(),c.opportunityId(),d,now)||!policy.priceApproved(a.role(),d,now))throw forbidden();
            Create normalized=new Create(c.terms(),owner,c.customerId(),c.opportunityId());
            Receipt r=execute(a,"POST","/api/v1/proposals",key,normalized,()->{
                UUID id=repo.insert(a,owner,team,normalized,d,now);at.success(id);return receipt(201,id,0,1);
            });
            Header h=visible(a,UUID.fromString(json.readTree(r.json()).get("id").asText()),true);references(a,h);return r;
        });
    }
    public Receipt revise(UUID id,Revise input,String key){
        return run("POST /api/v1/proposals/{id}/revisions",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,REVISE);references(a,h);Revise n=ProposalInput.revise(input);
            Instant now=clock.instant();Calculated d=calculate(n.terms(),now);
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
            if(!policy.transitionApproved(a.role(),n.fromState(),n.toState(),d,now)||!policy.approvedCommercialRules()&&!policy.priceApproved(a.role(),d,now))throw forbidden();
            if(policy.approvedCommercialRules()&&(n.evidence()==null||!n.synthetic()||n.toState()==State.WAITING&&h.customerId()==null))throw bad();
            return execute(a,"PUT","/api/v1/proposals/"+id+"/state",key,n,()->{
                current(h,n.expectedVersion(),n.expectedRevision());if(h.state()!=n.fromState())throw conflict("STATE_CONFLICT");
                repo.state(h,n.toState(),a.userId(),now,n.evidence(),n.synthetic());at.success(id);return receipt(200,id,h.version()+1,h.revision());
            });
        });
    }
    public Receipt accept(UUID id,Accept input,String key){
        return run("PUT /api/v1/proposals/{id}/acceptance",at->{
            Access a=access(at);Header h=visible(a,id,true);require(a,ACCEPT);references(a,h);Accept n=ProposalInput.accept(input);if(policy.approvedCommercialRules()&&(h.customerId()==null||n.confirmationEvidence()==null||!n.synthetic()))throw bad();
            if(h.revision()!=n.expectedRevision()||!Objects.equals(h.sentRevision(),n.expectedRevision())||h.sentAt()==null||
                (h.state()!=State.WAITING&&h.state()!=State.ACCEPTED))throw conflict("STATE_CONFLICT");
            Calculated d=repo.revision(id,n.expectedRevision()).terms();Instant now=clock.instant();
            if(!policy.acceptanceApproved(a.role(),d,h.sentAt(),now)||!policy.approvedCommercialRules()&&!policy.priceApproved(a.role(),d,now))throw forbidden();
            return execute(a,"PUT","/api/v1/proposals/"+id+"/acceptance",key,n,()->{
                current(h,n.expectedVersion(),n.expectedRevision());if(h.state()!=State.WAITING)throw conflict("STATE_CONFLICT");
                repo.accept(h,a.userId(),now,n.confirmationEvidence(),n.synthetic());at.success(id);return receipt(200,id,h.version()+1,h.revision());
            });
        });
    }
}

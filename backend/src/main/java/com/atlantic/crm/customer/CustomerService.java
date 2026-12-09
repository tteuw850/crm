package com.atlantic.crm.customer;

import com.atlantic.crm.identity.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.customer.CustomerDtos.*;
import static com.atlantic.crm.customer.CustomerErrors.*;
import static com.atlantic.crm.customer.JdbcCustomerRepository.Access;
import static com.atlantic.crm.identity.IdentityPorts.*;

/** Domain service: policy + current session + persisted capability + scoped SQL, before every replay. */
public final class CustomerService {
    static final String READ="customer.read",CREATE="customer.create",UPDATE="customer.update",
        FAVORITE="customer.favorite.manage",HISTORY="customer.history.read",INACTIVE="customer.inactive.read";
    private final JdbcCustomerRepository repo;
    private final Sessions sessions;
    private final CustomerPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public CustomerService(JdbcCustomerRepository repo,Sessions sessions,CustomerPolicy policy,Idempotency receipts,Audit audit,
            IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.repo=Objects.requireNonNull(repo);this.sessions=Objects.requireNonNull(sessions);this.policy=Objects.requireNonNull(policy);
        this.receipts=Objects.requireNonNull(receipts);this.audit=Objects.requireNonNull(audit);this.cursor=Objects.requireNonNull(cursor);
        this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    final class Attempt {
        final String action;final UUID correlation=UUID.randomUUID();UUID actor;
        Attempt(String action){this.action=action;}
        void success(UUID target){audit.success(event("SUCCESS",target,null));}
        Event event(String outcome,UUID target,String reason){return new Event(actor,action,"CUSTOMER",target,outcome,reason,correlation,clock.instant(),Map.of());}
    }
    private Access access(Attempt a){
        Principal before=sessions.current();if(before==null)throw unauthorized();
        repo.lockIdentity(before.userId());Principal current=sessions.current();
        if(!before.equals(current))throw unauthorized();
        a.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String capability){
        return a.capabilities().contains(capability)&&policy.approved(a.role(),capability,a.scope());
    }
    private boolean inactive(Access a){return !a.role().equals("SELLER_EXTERNAL")&&allowed(a,INACTIVE);}
    private void require(Access a,String capability){if(!allowed(a,capability))throw forbidden();}
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt a=new Attempt(action);
        try{return tx.execute(st->work.apply(a));}
        catch(RuntimeException failure){
            IdentityException safe=classify(failure);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(a.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){
                System.getLogger(CustomerService.class.getName()).log(System.Logger.Level.ERROR,"Customer audit unavailable; correlation="+a.correlation);
                throw unavailable();
            }
            throw safe;
        }
    }
    private static IdentityException classify(RuntimeException failure){
        if(failure instanceof IdentityException e)return e;
        for(Throwable t=failure;t!=null;t=t.getCause())if(t instanceof SQLException sql){
            if("23505".equals(sql.getSQLState()))return conflict("DUPLICATE_OR_CONFLICT");
            if(Set.of("23503","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");
        }
        return unavailable();
    }
    /** Audits controller-level malformed input without revealing an untrusted target. */
    IdentityException rejectInput(IdentityException failure){
        try{return run("CUSTOMER_INVALID_INPUT",attempt->{access(attempt);throw failure;});}
        catch(IdentityException safe){return safe;}
    }
    private String hash(Object canonical){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(canonical)));}
        catch(java.security.NoSuchAlgorithmException ex){throw unavailable();}
    }
    private Receipt receipt(int status,Object body){return new Receipt(status,json.writeValueAsString(body));}
    private String scope(Access a,Object filter){
        return "customer|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hash(filter);
    }
    private JdbcCustomerRepository.Row visible(Access a,UUID id,boolean lock){
        if(id==null)throw bad();if(!allowed(a,READ))throw missing();return repo.get(a,id,inactive(a),lock);
    }
    public Page<View> list(Filter input){
        return run("GET /api/v1/customers",attempt->{
            Access a=access(attempt);require(a,READ);Filter f=CustomerInput.filter(input);
            if(f.includeInactive()&&!inactive(a))throw forbidden();
            String binding=scope(a,new Filter(f.q(),f.city(),f.uf(),f.kind(),f.favoriteOnly(),f.includeInactive(),f.limit(),null));
            var rows=repo.list(a,f,cursor.decode(binding,f.cursor()));boolean more=rows.size()>f.limit();
            var items=rows.stream().limit(f.limit()).map(JdbcCustomerRepository::view).toList();
            return new Page<>(items,more?cursor.encode(binding,items.getLast().id()):null);
        });
    }
    public View get(UUID id){
        return run("GET /api/v1/customers/{id}",attempt->JdbcCustomerRepository.view(visible(access(attempt),id,false)));
    }
    public Receipt create(Create input,String key){return create(input,null,null,key);}
    public Receipt create(Create input,UUID ownerId,UUID teamId,String key){
        return run("POST /api/v1/customers",attempt->{
            Access a=access(attempt);require(a,READ);require(a,CREATE);
            boolean portfolio=policy.requiresPortfolio();
            if(!portfolio&&(ownerId!=null||teamId!=null))throw forbidden();
            Access destination=portfolio?repo.portfolio(a,ownerId,teamId):a;
            if(destination.teamId()==null)throw forbidden();
            Create n=CustomerInput.create(input);String k=CustomerInput.key(key);Instant now=clock.instant();
            Receipt r=receipts.execute(new Key(a.userId(),"POST","/api/v1/customers",k),hash(portfolio?new CustomerInput.Destination(n,ownerId,teamId):n),now,()->{
                if(portfolio)repo.verifyPortfolioUnique(destination,n);
                var e=repo.insert(destination,n,now);
                repo.history(e.id,0,List.of("kind","name","email","phone","document","city","uf"),a.userId(),now,"CREATED");
                attempt.success(e.id);return receipt(201,new Mutation(e.id,0));
            });
            // Even a create replay must reauthorize the resource returned by the receipt.
            UUID id=UUID.fromString(json.readTree(r.json()).get("id").asText());var e=visible(a,id,true).entity();
            if(!destination.userId().equals(e.ownerUserId)||!destination.teamId().equals(e.teamId))throw missing();
            return r;
        });
    }
    public Receipt patch(UUID id,Patch input,String key){
        return run("PATCH /api/v1/customers/{id}",attempt->{
            Access a=access(attempt);var e=visible(a,id,true).entity();require(a,UPDATE);
            Patch n=CustomerInput.patch(input);String k=CustomerInput.key(key);Instant now=clock.instant();
            return receipts.execute(new Key(a.userId(),"PATCH","/api/v1/customers/"+id,k),hash(n),now,()->{
                if(e.version!=n.expectedVersion())throw conflict("VERSION_CONFLICT");
                Create merged=CustomerInput.merge(e,n);var changed=CustomerInput.changed(e,merged);
                if(changed.isEmpty()){attempt.success(id);return receipt(200,new Mutation(id,e.version));}
                repo.update(e,merged,now);repo.history(id,e.version+1,changed,a.userId(),now,"UPDATED");
                attempt.success(id);return receipt(200,new Mutation(id,e.version+1));
            });
        });
    }
    public Receipt favorite(UUID id,Favorite input,String key){
        return run("PUT /api/v1/customers/{id}/favorite",attempt->{
            Access a=access(attempt);var e=visible(a,id,true).entity();require(a,FAVORITE);
            if(input==null||input.expectedVersion()<0)throw bad();String k=CustomerInput.key(key);Instant now=clock.instant();
            return receipts.execute(new Key(a.userId(),"PUT","/api/v1/customers/"+id+"/favorite",k),hash(input),now,()->{
                if(e.version!=input.expectedVersion())throw conflict("VERSION_CONFLICT");
                if(repo.favorite(a.userId(),id,input.favorite(),now))attempt.success(id);
                return receipt(200,new FavoriteView(id,e.version,input.favorite()));
            });
        });
    }
    public Page<History> history(UUID id,int limit,String token){
        return run("GET /api/v1/customers/{id}/history",attempt->{
            Access a=access(attempt);visible(a,id,false);require(a,HISTORY);
            if(limit<1||limit>100)throw bad();String binding=scope(a,List.of("history",id.toString(),limit));
            var rows=repo.history(id,cursor.decode(binding,token),limit);boolean more=rows.size()>limit;
            var items=rows.stream().limit(limit).toList();return new Page<>(items,more?cursor.encode(binding,items.getLast().id()):null);
        });
    }
}

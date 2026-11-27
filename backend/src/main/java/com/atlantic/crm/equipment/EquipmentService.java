package com.atlantic.crm.equipment;
import com.atlantic.crm.customer.CustomerPolicy;
import com.atlantic.crm.identity.*;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.equipment.EquipmentModel.*;
import static com.atlantic.crm.equipment.EquipmentErrors.*;
import static com.atlantic.crm.equipment.EquipmentPolicy.Operation;
import static com.atlantic.crm.equipment.JdbcEquipmentRepository.Access;
import static com.atlantic.crm.identity.IdentityPorts.*;

/** Internal use cases; no bean, endpoint, or implicit permission grant. */
public final class EquipmentService {
    private final JdbcEquipmentRepository repo;
    private final Sessions sessions;
    private final CustomerPolicy customers;
    private final EquipmentPolicy policy;
    private final RegistrationReceipts receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public EquipmentService(JdbcEquipmentRepository repo,Sessions sessions,CustomerPolicy customers,
        EquipmentPolicy policy,RegistrationReceipts receipts,Audit audit,IdentityCursor cursor,
        ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.repo=Objects.requireNonNull(repo);this.sessions=Objects.requireNonNull(sessions);
        this.customers=Objects.requireNonNull(customers);this.policy=Objects.requireNonNull(policy);
        this.receipts=Objects.requireNonNull(receipts);this.audit=Objects.requireNonNull(audit);
        this.cursor=Objects.requireNonNull(cursor);this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    final class Attempt {
        final String action; final UUID correlation=UUID.randomUUID(); UUID actor;
        Attempt(String action){this.action=action;}
        Event event(String outcome,UUID target,String reason){
            return new Event(actor,action,"EQUIPMENT",target,outcome,reason,correlation,clock.instant(),Map.of());
        }
        void success(UUID target){audit.success(event("SUCCESS",target,null));}
    }
    private Access access(Attempt attempt){
        Principal before=sessions.current();if(before==null)throw unauthorized();
        repo.lockIdentity(before.userId());Principal current=sessions.current();
        if(!before.equals(current))throw unauthorized();
        attempt.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String capability,Operation op){
        return a.capabilities().contains(capability)&&customers.approved(a.role(),capability,a.scope())
            &&policy.approved(a.role(),a.scope(),op);
    }
    private boolean canRead(Access a){return allowed(a,"customer.read",Operation.READ);}
    private View visible(Access a,UUID id,boolean lock){
        if(id==null)throw bad();if(!canRead(a))throw missing();return repo.get(a,id,lock);
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt a=new Attempt(action);
        try{return tx.execute(st->work.apply(a));}
        catch(RuntimeException failure){
            IdentityException safe=classify(failure);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(a.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){throw unavailable();}
            throw safe;
        }
    }
    private static IdentityException classify(RuntimeException failure){
        if(failure instanceof IdentityException e)return e;
        for(Throwable t=failure;t!=null;t=t.getCause())if(t instanceof SQLException sql&&
            Set.of("23503","23505","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");
        return unavailable();
    }
    private String hash(Object value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}
        catch(java.security.NoSuchAlgorithmException e){throw unavailable();}
    }
    public UUID register(Register input,String key){
        return run("EQUIPMENT_REGISTER",attempt->{
            Access a=access(attempt);Register data=EquipmentInput.register(input);
            if(!canRead(a))throw missing();repo.requireCustomer(a,data.customerId(),true);
            if(!allowed(a,"customer.update",Operation.REGISTER))throw forbidden();
            String k=EquipmentInput.key(key);Instant now=clock.instant();
            UUID id=receipts.execute(a.userId(),k,hash(data),now,()->{
                UUID created=repo.insert(data,now);attempt.success(created);return created;
            });
            if(!data.customerId().equals(visible(a,id,true).customerId()))throw unavailable();
            return id;
        });
    }
    public View get(UUID id){return run("EQUIPMENT_READ",attempt->visible(access(attempt),id,false));}
    public Page search(Filter input){
        return run("EQUIPMENT_SEARCH",attempt->{
            Access a=access(attempt);if(!canRead(a))throw forbidden();
            Filter f=EquipmentInput.filter(input);
            if(f.customerId()!=null)repo.requireCustomer(a,f.customerId(),false);
            String scope="equipment|"+a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+
                hash(new Filter(f.customerId(),f.model(),f.serial(),f.limit(),null));
            var rows=repo.search(a,f,cursor.decode(scope,f.cursor()));
            var items=rows.stream().limit(f.limit()).toList();
            return new Page(items,rows.size()>f.limit()?cursor.encode(scope,items.getLast().id()):null);
        });
    }
}

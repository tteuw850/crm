package com.atlantic.crm.task;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.task.TaskModel.*;
import static com.atlantic.crm.task.TaskPolicy.*;
import static com.atlantic.crm.task.JdbcTaskRepository.Row;

public final class TaskService {
    private final JdbcTaskRepository repo;
    private final Sessions sessions;
    private final TaskPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public TaskService(JdbcTaskRepository repo,Sessions sessions,TaskPolicy policy,Idempotency receipts,
        Audit audit,IdentityCursor cursor,ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.repo=Objects.requireNonNull(repo);this.sessions=Objects.requireNonNull(sessions);
        this.policy=Objects.requireNonNull(policy);this.receipts=Objects.requireNonNull(receipts);
        this.audit=Objects.requireNonNull(audit);this.cursor=Objects.requireNonNull(cursor);
        this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    final class Attempt {
        final String action;final UUID correlation=UUID.randomUUID();UUID actor;
        Attempt(String action){this.action=action;}
        Event event(String outcome,UUID target,String reason){return new Event(actor,action,"TASK",target,outcome,reason,correlation,now(),Map.of());}
        void success(UUID target){audit.success(event("SUCCESS",target,null));}
    }
    private Actor actor(Attempt a){
        Principal before=sessions.current();if(before==null)throw unauthorized();
        repo.lockIdentity(before.userId());Principal current=sessions.current();
        if(!before.equals(current))throw unauthorized();
        a.actor=current.userId();return repo.actor(current.userId(),current.authzVersion());
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt a=new Attempt(action);
        try{return tx.execute(st->work.apply(a));}
        catch(RuntimeException failure){
            IdentityException e=classify(failure);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(a.event(e.status()<500?"DENIED":"FAILURE",null,e.code())));}
            catch(RuntimeException auditFailure){throw unavailable();}
            throw e;
        }
    }
    private static IdentityException classify(RuntimeException failure){
        if(failure instanceof IdentityException e)return e;
        for(Throwable t=failure;t!=null;t=t.getCause())if(t instanceof SQLException sql&&Set.of("23503","23505","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");
        return unavailable();
    }
    IdentityException rejectInput(IdentityException failure){
        try{return run("TASK_INVALID_INPUT",a->{actor(a);throw failure;});}
        catch(IdentityException e){return e;}
    }
    private String hash(Object canonical){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(canonical)));}
        catch(java.security.NoSuchAlgorithmException ex){throw unavailable();}
    }
    private Receipt receipt(int status,UUID id,long version){return new Receipt(status,json.writeValueAsString(new Mutation(id,version)));}
    private String binding(Actor a,Scope scope,Object filter){
        return "task|"+a.id()+"|"+a.authzVersion()+"|"+a.role()+"|"+scope+"|"+a.teamId()+"|"+hash(filter);
    }
    private Scope require(Actor a,Operation operation){return TaskPolicy.require(policy,a,operation);}
    private void checkScope(Actor a,Scope scope,UUID assignee,UUID team){
        if(!TaskPolicy.visible(a,scope,assignee,team))throw forbidden();
    }
    private Row visible(Actor a,UUID id,boolean lock){return repo.get(a,require(a,Operation.READ),id,lock);}
    private void check(Actor a,Operation op,Row row){checkScope(a,require(a,op),row.draft().assigneeId(),row.team());}
    private boolean linkVisible(Actor a,Draft d,UUID team){
        if(d.customerId()==null)return true;
        try{
            Scope scope=require(a,Operation.LINK_CUSTOMER);
            return TaskPolicy.visible(a,scope,d.assigneeId(),team)&&policy.mayLinkCustomer(a,d.customerId(),d.assigneeId(),team)
                &&repo.customerVisible(a,d.customerId(),team,scope);
        }catch(IdentityException e){if(e.status()==403||e.status()==404)return false;throw e;}
    }
    private void checkLink(Actor a,Draft d,UUID team){if(!linkVisible(a,d,team))throw missing();}
    private void checkAssignment(Actor a,Draft d,UUID team){
        checkScope(a,require(a,Operation.ASSIGN),d.assigneeId(),team);
        if(!policy.mayAssign(a,d.assigneeId(),team)||!team.equals(repo.assigneeTeam(d.assigneeId())))throw missing();
    }
    private View view(Actor a,Row row,Instant now){
        Draft d=row.draft();
        return new View(row.id(),d.title(),d.description(),d.assigneeId(),row.team(),d.priority(),d.dueAt(),
            row.status(),overdue(row.status(),d.dueAt(),now),linkVisible(a,d,row.team())?d.customerId():null,
            row.version(),row.createdAt(),row.updatedAt());
    }
    public Page<View> list(Filter input){
        return run("GET /api/v1/tasks",attempt->{
            Actor a=actor(attempt);Scope scope=require(a,Operation.READ);Filter f=validate(input);Instant now=now();
            String binding=binding(a,scope,new Filter(f.q(),f.status(),f.assigneeId(),f.priority(),f.overdue(),f.limit(),null));
            var rows=repo.list(a,scope,f,cursor.decode(binding,f.cursor()),now);
            var items=rows.stream().limit(f.limit()).map(r->view(a,r,now)).toList();
            return new Page<>(items,rows.size()>f.limit()?cursor.encode(binding,items.getLast().id()):null);
        });
    }
    public View get(UUID id){return run("GET /api/v1/tasks/{id}",attempt->{Actor a=actor(attempt);return view(a,visible(a,id,false),now());});}
    public Receipt create(Draft input,String key){
        return run("POST /api/v1/tasks",attempt->{
            Actor a=actor(attempt);Scope read=require(a,Operation.READ),write=require(a,Operation.CREATE);
            Draft d=validate(input);String k=TaskModel.key(key);Instant now=now();
            // Do not resolve arbitrary assignee IDs before checking explicit assignment policy.
            if(a.teamId()==null&&write!=Scope.GLOBAL)throw forbidden();
            UUID team=write==Scope.GLOBAL?repo.assigneeTeam(d.assigneeId()):a.teamId();checkScope(a,read,d.assigneeId(),team);checkScope(a,write,d.assigneeId(),team);
            checkAssignment(a,d,team);checkLink(a,d,team);
            Receipt r=receipts.execute(new Key(a.id(),"POST","/api/v1/tasks",k),hash(d),now,()->{
                UUID id=repo.insert(d,team,now);
                repo.history(id,0,List.of("title","description","assigneeId","priority","dueAt","customerId","status"),a.id(),now,"CREATED");
                attempt.success(id);return receipt(201,id,0);
            });
            UUID id=UUID.fromString(json.readTree(r.json()).get("id").asText());Row row=visible(a,id,true);
            check(a,Operation.CREATE,row);checkAssignment(a,row.draft(),row.team());checkLink(a,row.draft(),row.team());
            return r;
        });
    }
    public Receipt update(UUID id,Update input,String key){
        return run("PUT /api/v1/tasks/{id}",attempt->{
            Actor a=actor(attempt);Row old=visible(a,id,true);check(a,Operation.UPDATE,old);
            if(input==null)throw bad();version(input.expectedVersion());Draft d=validate(input.draft());String k=TaskModel.key(key);
            checkScope(a,require(a,Operation.READ),d.assigneeId(),old.team());checkScope(a,require(a,Operation.UPDATE),d.assigneeId(),old.team());
            // Authorize both the old and new references, including a replay or clearing a link.
            checkLink(a,old.draft(),old.team());checkLink(a,d,old.team());
            checkAssignment(a,d,old.team());
            Instant now=now();Update canonical=new Update(input.expectedVersion(),d);
            return receipts.execute(new Key(a.id(),"PUT","/api/v1/tasks/"+id,k),hash(canonical),now,()->{
                if(old.version()!=input.expectedVersion())throw conflict("VERSION_CONFLICT");
                if(old.status()!=Status.OPEN)throw conflict("TASK_TERMINAL");
                List<String> changed=changed(old.draft(),d);
                if(changed.isEmpty()){attempt.success(id);return receipt(200,id,old.version());}
                repo.update(old,d,old.status(),now);repo.history(id,old.version()+1,changed,a.id(),now,"UPDATED");
                attempt.success(id);return receipt(200,id,old.version()+1);
            });
        });
    }
    private static List<String> changed(Draft old,Draft next){
        var fields=new ArrayList<String>();
        if(!Objects.equals(old.title(),next.title()))fields.add("title");
        if(!Objects.equals(old.description(),next.description()))fields.add("description");
        if(!Objects.equals(old.assigneeId(),next.assigneeId()))fields.add("assigneeId");
        if(old.priority()!=next.priority())fields.add("priority");
        if(!Objects.equals(old.dueAt(),next.dueAt()))fields.add("dueAt");
        if(!Objects.equals(old.customerId(),next.customerId()))fields.add("customerId");
        return List.copyOf(fields);
    }
    public Receipt transition(UUID id,Transition input,Status next,String key){
        return run("POST /api/v1/tasks/{id}/"+(next==Status.COMPLETED?"complete":"cancel"),attempt->{
            Actor a=actor(attempt);Row old=visible(a,id,true);
            if(next!=Status.COMPLETED&&next!=Status.CANCELLED)throw bad();
            Operation op=next==Status.COMPLETED?Operation.COMPLETE:Operation.CANCEL;
            check(a,op,old);checkLink(a,old.draft(),old.team());
            if(input==null)throw bad();version(input.expectedVersion());String k=TaskModel.key(key);Instant now=now();
            String route="/api/v1/tasks/"+id+(next==Status.COMPLETED?"/complete":"/cancel");
            return receipts.execute(new Key(a.id(),"POST",route,k),hash(input),now,()->{
                if(old.version()!=input.expectedVersion())throw conflict("VERSION_CONFLICT");
                TaskModel.transition(old.status(),next);
                repo.update(old,old.draft(),next,now);
                repo.history(id,old.version()+1,List.of("status"),a.id(),now,next.name());
                attempt.success(id);return receipt(200,id,old.version()+1);
            });
        });
    }
    public Page<History> history(UUID id,int limit,String token){
        return run("GET /api/v1/tasks/{id}/history",attempt->{
            Actor a=actor(attempt);Row row=visible(a,id,false);check(a,Operation.HISTORY,row);
            if(limit<1||limit>100)throw bad();
            String binding=binding(a,require(a,Operation.READ),List.of("history",id.toString(),limit,require(a,Operation.HISTORY).name()));
            var rows=repo.history(id,cursor.decode(binding,token),limit);
            var items=rows.stream().limit(limit).toList();
            return new Page<>(items,rows.size()>limit?cursor.encode(binding,items.getLast().id()):null);
        });
    }
}

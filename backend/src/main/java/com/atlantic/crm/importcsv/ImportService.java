package com.atlantic.crm.importcsv;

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
import static com.atlantic.crm.importcsv.ImportModel.*;
import static com.atlantic.crm.importcsv.ImportErrors.*;
import static com.atlantic.crm.importcsv.JdbcImportRepository.Access;
import static com.atlantic.crm.identity.IdentityPorts.*;

public final class ImportService {
    static final String PREVIEW="importcsv.preview",COMMIT="importcsv.commit",CREATE="lead.create",QUEUE="lead.queue.read";
    private final JdbcImportRepository repo;
    private final Sessions sessions;
    private final ImportPolicy policy;
    private final Idempotency receipts;
    private final Audit audit;
    private final PreviewToken tokens;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx,independent;
    public ImportService(JdbcImportRepository repo,Sessions sessions,ImportPolicy policy,Idempotency receipts,Audit audit,
        byte[] tokenKey,ObjectMapper json,Clock clock,PlatformTransactionManager manager){
        this.repo=Objects.requireNonNull(repo);this.sessions=Objects.requireNonNull(sessions);this.policy=Objects.requireNonNull(policy);
        this.receipts=Objects.requireNonNull(receipts);this.audit=Objects.requireNonNull(audit);this.tokens=new PreviewToken(tokenKey);
        this.json=Objects.requireNonNull(json);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private final class Attempt{
        final String action;final UUID correlation=UUID.randomUUID();UUID actor;
        Attempt(String action){this.action=action;}
        Event event(String outcome,UUID target,String code){return new Event(actor,action,"IMPORTCSV",target,outcome,code,correlation,clock.instant(),Map.of());}
        void success(UUID id){audit.success(event("SUCCESS",id,null));}
    }
    private Access access(Attempt at){
        Principal first=sessions.current();if(first==null)throw unauthorized();
        repo.lockIdentity(first.userId());Principal current=sessions.current();
        if(!first.equals(current))throw unauthorized();at.actor=current.userId();return repo.access(current.userId(),current.authzVersion());
    }
    private boolean allowed(Access a,String cap){return a.capabilities().contains(cap)&&policy.approved(a.role(),cap,a.scope());}
    private void require(Access a,String cap){if(!allowed(a,cap))throw forbidden();}
    private void authorize(Access a,boolean commit){
        require(a,PREVIEW);require(a,CREATE);require(a,QUEUE);if(commit)require(a,COMMIT);
        if(a.teamId()==null||!policy.queueEligible(a.userId(),a.role(),a.teamId())||!policy.formatAndDedupApproved(a.role(),a.scope(),a.teamId()))throw forbidden();
    }
    private <T>T run(String action,Function<Attempt,T> work){
        Attempt at=new Attempt(action);try{return tx.execute(st->work.apply(at));}
        catch(RuntimeException ex){
            IdentityException safe=classifyFailure(ex);
            try{independent.executeWithoutResult(st->audit.deniedOrFailed(at.event(safe.status()<500?"DENIED":"FAILURE",null,safe.code())));}
            catch(RuntimeException auditFailure){System.getLogger(ImportService.class.getName()).log(System.Logger.Level.ERROR,"Import audit unavailable; correlation="+at.correlation);throw unavailable();}
            throw safe;
        }
    }
    private static IdentityException classifyFailure(RuntimeException ex){
        if(ex instanceof IdentityException e)return e;
        for(Throwable t=ex;t!=null;t=t.getCause())if(t instanceof SQLException sql&&Set.of("23505","23503","40001","40P01").contains(sql.getSQLState()))return conflict("CONCURRENT_CONFLICT");
        return unavailable();
    }
    IdentityException rejectInput(IdentityException e){try{return run("IMPORTCSV_INVALID_INPUT",at->{access(at);throw e;});}catch(IdentityException safe){return safe;}}
    private String hashBytes(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(java.security.NoSuchAlgorithmException e){throw unavailable();}}
    private String hash(Object v){return hashBytes(json.writeValueAsBytes(v));}
    private String binding(Access a,String csv){return a.userId()+"|"+a.authzVersion()+"|"+a.role()+"|"+a.scope()+"|"+a.teamId()+"|"+hashBytes(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    private record Ready(LeadRow row,String hash){}
    private record Plan(List<RowResult> results,List<Ready> ready,int duplicates,int blocked){}
    private Plan plan(Access a,List<Parsed> parsed,UUID owner){
        List<RowResult> results=new ArrayList<>();List<Ready> ready=new ArrayList<>();Map<String,String> seen=new HashMap<>();
        int duplicates=0,blocked=0;
        for(var p:parsed){
            if(p.error()!=null){results.add(new RowResult(p.row(),Status.INVALID,p.error()));blocked++;continue;}
            LeadRow row=p.data();if(!policy.originApproved(a.role(),row.origin())){results.add(new RowResult(p.row(),Status.POLICY_DENIED,"ORIGIN_NOT_APPROVED"));blocked++;continue;}
            String hash=hash(row);String old=seen.get(row.phone());
            if(old==null){old=(owner==null?repo.priorHash(a,row.phone()):repo.portfolioHash(a,owner,row.phone())).orElse(null);
                if(old==null&&owner!=null&&repo.existingPortfolioPhone(a,owner,row.phone()))old="existing-portfolio-conflict";
                seen.put(row.phone(),old==null?hash:old);}
            if(old==null){ready.add(new Ready(row,hash));results.add(new RowResult(p.row(),Status.READY,null));}
            else if(old.equals(hash)){duplicates++;results.add(new RowResult(p.row(),Status.DUPLICATE,"EXACT_DUPLICATE"));}
            else{blocked++;results.add(new RowResult(p.row(),Status.CONFLICT,"PHONE_CONFLICT"));}
        }
        return new Plan(List.copyOf(results),List.copyOf(ready),duplicates,blocked);
    }
    public Preview preview(String csv){return preview(csv,null);}
    private Access target(Access a,UUID owner,boolean commit){
        require(a,PREVIEW);require(a,CREATE);require(a,QUEUE);if(commit)require(a,COMMIT);
        if(policy.requiresPortfolio()&&owner==null)throw bad();
        Access dest=owner==null?a:repo.portfolio(a,owner);authorize(dest,commit);return dest;
    }
    public Preview preview(String csv,UUID owner){
        return run("POST /api/v1/lead-imports/preview",at->{Access a=target(access(at),owner,false);var parsed=CsvParser.parse(csv);var p=plan(a,parsed,owner);
            String token=tokens.issue(binding(a,csv)+"|"+owner,hash(p.results()),clock.instant());
            at.success(null);return new Preview(p.results(),p.ready().size(),p.duplicates(),p.blocked(),token);
        });
    }
    public Receipt commit(String csv,String token,String key){return commit(csv,token,key,null);}
    public Receipt commit(String csv,String token,String key,UUID owner){
        return run("POST /api/v1/lead-imports",at->{Access a=target(access(at),owner,true);var parsed=CsvParser.parse(csv);String binding=binding(a,csv)+"|"+owner;
            var claim=tokens.verify(binding,token);
            if(key==null||!key.matches("[!-~]{1,128}"))throw bad();
            // Recheck current per-row policy before replay, never return an old receipt after origin approval is withdrawn.
            for(var p:parsed)if(p.data()!=null&&!policy.originApproved(a.role(),p.data().origin()))throw forbidden();
            return receipts.execute(new Key(a.userId(),"POST","/api/v1/lead-imports",key),hash(List.of(binding,token)),clock.instant(),()->{
                Instant now=clock.instant();if(now.getEpochSecond()>=claim.expires())throw conflict("PREVIEW_EXPIRED");
                Plan p=plan(a,parsed,owner);if(!hash(p.results()).equals(claim.plan()))throw conflict("PREVIEW_STALE");
                if(p.blocked()>0)throw conflict("IMPORT_BLOCKED");
                UUID batch=UUID.randomUUID();
                for(Ready ready:p.ready()){
                    UUID lead=owner==null?repo.insert(a,ready.row(),ready.hash(),batch,now):repo.insertPortfolio(a,owner,ready.row(),ready.hash(),batch,now);
                    audit.success(new Event(a.userId(),"POST /api/v1/lead-imports","LEAD",lead,"SUCCESS",null,at.correlation,now,Map.of()));
                }
                at.success(batch);return new Receipt(201,json.writeValueAsString(new Result(batch,p.ready().size(),p.duplicates())));
            });
        });
    }
}

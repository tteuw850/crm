package com.atlantic.crm.notice;

import com.atlantic.crm.identity.IdentityDtos.RoleCode;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Audit;
import com.atlantic.crm.identity.IdentityPorts.Event;
import java.time.Clock;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import static com.atlantic.crm.notice.NoticeModel.*;

/** Internal candidate service; only an authorized composition may instantiate it. */
public final class NoticeService {
    @FunctionalInterface public interface AccessResolver {
        /** Revalidate session, active role, grants, team scope and lock identity in this transaction. */
        Access lockAndResolve();
    }
    private final JdbcNoticeStore store;
    private final AccessResolver access;
    private final Audit audit;
    private final Clock clock;
    private final Limits limits;
    private final TransactionTemplate tx, independent;
    public NoticeService(JdbcNoticeStore store,AccessResolver access,Audit audit,Clock clock,
                         Limits limits,PlatformTransactionManager manager){
        this.store=Objects.requireNonNull(store);this.access=Objects.requireNonNull(access);
        this.audit=Objects.requireNonNull(audit);this.clock=Objects.requireNonNull(clock);
        this.limits=Objects.requireNonNull(limits);
        tx=new TransactionTemplate(manager);independent=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private static IdentityException fail(int status,String code){return new IdentityException(status,code);}
    private Access resolved(){
        var a=access.lockAndResolve();
        if(a==null)throw fail(401,"SESSION_REQUIRED");
        return a;
    }
    public UUID publish(UUID commandId,Publish input){
        UUID correlation=UUID.randomUUID();
        UUID[] actor={null};
        try {
            return Objects.requireNonNull(tx.execute(status->{
                var a=resolved();actor[0]=a.actorId();
                if(a.role()!=RoleCode.MASTER||!a.publishApproved())
                    throw fail(403,"FORBIDDEN");
                var p=validated(input,commandId);
                if(p.audience()==Audience.GLOBAL&&!a.globalPublishApproved())
                    throw fail(403,"FORBIDDEN");
                if(p.audience()==Audience.TEAMS&&!a.publishableTeamIds().containsAll(p.teamIds()))
                    throw fail(403,"FORBIDDEN");
                var old=store.find(a.actorId(),commandId);
                if(old.isPresent())return replay(old.get(),p);
                var now=clock.instant();
                if(!p.validUntil().isAfter(now))throw fail(400,"INVALID_NOTICE_VALIDITY");
                var id=UUID.randomUUID();
                if(!store.insert(id,a.actorId(),commandId,p,now))
                    return replay(store.find(a.actorId(),commandId)
                        .orElseThrow(()->fail(503,"NOTICE_UNAVAILABLE")),p);
                audit.success(new Event(a.actorId(),"NOTICE_PUBLISH","NOTICE",id,"SUCCESS",
                    null,correlation,now,Map.of()));
                return id;
            }));
        }catch(RuntimeException e){
            var safe=e instanceof IdentityException ie?ie:fail(503,"NOTICE_UNAVAILABLE");
            try{
                independent.executeWithoutResult(s->audit.deniedOrFailed(new Event(actor[0],
                    "NOTICE_PUBLISH","NOTICE",null,safe.status()==403||safe.status()==401?"DENIED":"FAILURE",
                    safe.code(),correlation,clock.instant(),Map.of())));
            }catch(RuntimeException ignored){throw fail(503,"NOTICE_AUDIT_UNAVAILABLE");}
            throw safe;
        }
    }
    private UUID replay(Stored old,Publish p){
        if(!old.command().equals(p))throw fail(409,"NOTICE_COMMAND_CONFLICT");
        return old.id();
    }
    public Page current(int limit,UUID after){
        return Objects.requireNonNull(tx.execute(status->{
            var a=resolved();
            if(!a.readApproved())throw fail(403,"FORBIDDEN");
            if(limit<1||limit>limits.page())throw fail(400,"INVALID_NOTICE_PAGE");
            return store.current(a.activeTeamIds(),clock.instant(),limit,after);
        }));
    }
    public record ApiPage(List<View> items,String nextCursor){}
    public ApiPage page(boolean history,int limit,String token,com.atlantic.crm.identity.IdentityCursor cursor){
        return Objects.requireNonNull(tx.execute(status->{
            var a=resolved();
            if(history?(a.role()!=RoleCode.MASTER||!a.historyApproved()):!a.readApproved())
                throw fail(403,"FORBIDDEN");
            if(limit<1||limit>limits.page())throw fail(400,"INVALID_NOTICE_PAGE");
            String binding="notices|"+history+"|"+a.actorId()+"|"+a.authzVersion()+"|"+a.role()+"|"+
                a.activeTeamIds().stream().sorted().toList()+"|"+limit;
            UUID after=cursor.decode(binding,token);
            Page p=history?store.history(limit,after):store.current(a.activeTeamIds(),clock.instant(),limit,after);
            return new ApiPage(p.items(),p.nextCursor()==null?null:cursor.encode(binding,p.nextCursor()));
        }));
    }
    private Publish validated(Publish p,UUID command){
        if(command==null||p==null||p.title()==null||p.content()==null||
            p.title().isBlank()||p.content().isBlank()||p.title().length()>limits.title()||
            p.content().length()>limits.content()||p.audience()==null||p.validFrom()==null||
            p.validUntil()==null||!p.validUntil().isAfter(p.validFrom())||
            p.validFrom().getNano()%1000!=0||p.validUntil().getNano()%1000!=0||
            p.teamIds().size()>limits.targets()||
            (p.audience()==Audience.GLOBAL&&!p.teamIds().isEmpty())||
            (p.audience()==Audience.TEAMS&&p.teamIds().isEmpty()))
            throw fail(400,"INVALID_NOTICE");
        return p;
    }
}


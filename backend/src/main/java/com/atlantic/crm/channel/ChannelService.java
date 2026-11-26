package com.atlantic.crm.channel;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.channel.ChannelModel.*;

public final class ChannelService {
    private final ChannelRepository repo;
    private final ChannelAccess access;
    private final Sessions sessions;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final TransactionTemplate independent;
    public ChannelService(ChannelRepository repo,ChannelAccess access,Sessions sessions,Idempotency receipts,
            Audit audit,IdentityCursor cursor,Clock clock,ObjectMapper json,PlatformTransactionManager manager) {
        this.repo=Objects.requireNonNull(repo); this.access=Objects.requireNonNull(access);
        this.sessions=Objects.requireNonNull(sessions); this.receipts=Objects.requireNonNull(receipts);
        this.audit=Objects.requireNonNull(audit); this.cursor=Objects.requireNonNull(cursor);
        this.clock=Objects.requireNonNull(clock); this.json=Objects.requireNonNull(json);
        tx=new TransactionTemplate(manager); independent=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private record Context(Principal principal,ChannelAccess.Scope scope,UUID correlation) {}
    private static IdentityException failure(int status,String code) { return new IdentityException(status,code); }
    private static IdentityException missing() { return failure(404,"NOT_FOUND"); }
    private static IdentityException forbidden() { return failure(403,"FORBIDDEN"); }
    private <T>T boundary(String action,Function<Context,T> work) {
        AtomicReference<Principal> actor=new AtomicReference<>();
        UUID correlation=UUID.randomUUID();
        try {
            return tx.execute(s->{
                Principal p=sessions.current();
                if(p==null||p.userId()==null)throw failure(401,"SESSION_REQUIRED");
                actor.set(p);
                var scope=Objects.requireNonNull(access.lockAndResolve(p));
                if(!p.equals(sessions.current()))throw failure(401,"SESSION_REQUIRED");
                return work.apply(new Context(p,scope,correlation));
            });
        } catch(RuntimeException ex) {
            IdentityException safe=safeFailure(ex);
            try {
                independent.executeWithoutResult(s->audit.deniedOrFailed(new Event(
                    actor.get()==null?null:actor.get().userId(),action,"CHANNEL",null,
                    Set.of(401,403,404,409).contains(safe.status())?"DENIED":"FAILURE",
                    safe.code(),correlation,clock.instant(),Map.of())));
            } catch(RuntimeException auditFailure) { throw failure(503,"CHANNEL_AUDIT_UNAVAILABLE"); }
            throw safe;
        }
    }
    private static IdentityException safeFailure(RuntimeException ex) {
        if(ex instanceof IdentityException e)return e;
        for(Throwable t=ex;t!=null;t=t.getCause())
            if(t instanceof java.sql.SQLException sql && Set.of("23505","23503","40001","40P01").contains(Objects.toString(sql.getSQLState(),"")))
                return failure(409,"PERSISTENCE_CONFLICT");
        return failure(503,"CHANNEL_DEPENDENCY_UNAVAILABLE");
    }
    private static boolean visible(Context c,Channel ch) {
        return c.scope.has("channel.read")&&!ch.teamIds().isEmpty()&&c.scope.teamIds().containsAll(ch.teamIds())
            &&(ch.kind()!=Kind.WHATSAPP_PERSONAL || (c.scope.has("channel.personal.access")
                &&c.scope.personalReadOwners().contains(ch.ownerUserId())));
    }
    private static void manage(Context c,Channel ch) {
        if(!visible(c,ch))throw missing();
        if(!c.scope.has("channel.manage")||(ch.kind()==Kind.WHATSAPP_PERSONAL
                &&!c.scope.personalManageOwners().contains(ch.ownerUserId())))throw forbidden();
    }
    private Channel existing(Context c,UUID id,boolean lock) {
        Channel ch=repo.find(id,lock).orElseThrow(ChannelService::missing);
        if(!visible(c,ch))throw missing(); return ch;
    }
    private void validateTarget(Context c,List<UUID> teams,UUID owner) {
        if(!c.scope.teamIds().containsAll(teams))throw missing();
        if(teams.size()!=1)throw failure(409,"MULTI_TEAM_POLICY_PENDING");
        if(owner!=null) {
            if(!c.scope.has("channel.personal.access")||!c.scope.personalReadOwners().contains(owner)
                ||!c.scope.personalManageOwners().contains(owner))throw forbidden();
            if(!access.eligibleOwner(owner,teams))throw missing();
        }
    }
    private String scopeKey(Context c,Kind kind,int limit) {
        return c.principal.userId()+"|"+c.principal.authzVersion()+"|channels|"+kind+"|"+limit+"|"+
            new TreeSet<>(c.scope.capabilities())+"|"+new TreeSet<>(c.scope.teamIds())+"|"+new TreeSet<>(c.scope.personalReadOwners());
    }
    public Page list(Kind kind,int limit,String token) {
        return boundary("GET /channels",c->{
            if(!c.scope.has("channel.read"))throw forbidden();
            ChannelInput.limit(limit); String scope=scopeKey(c,kind,limit);
            var rows=repo.list(c.scope,kind,cursor.decode(scope,token),limit+1);
            List<Channel> items=rows.subList(0,Math.min(limit,rows.size()));
            return new Page(items,rows.size()>limit?cursor.encode(scope,items.getLast().id()):null);
        });
    }
    public Channel get(UUID id) {
        return boundary("GET /channels/{id}",c->existing(c,id,false));
    }
    private String hash(Object input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private Receipt recorded(Context c,String action,String method,String route,String key,Object input,
                             int status,Function<Context,Channel> effect) {
        Receipt r=receipts.execute(new Key(c.principal.userId(),method,route,ChannelInput.key(key)),hash(input),clock.instant(),()->{
            Channel ch=effect.apply(c);
            audit.success(new Event(c.principal.userId(),action,"CHANNEL",ch.id(),"SUCCESS",null,
                c.correlation,clock.instant(),Map.of()));
            return new Receipt(status,json.writeValueAsString(ch));
        });
        if(r.status()!=status||r.json()==null)throw failure(503,"INVALID_CHANNEL_RECEIPT");
        Channel historic=json.readValue(r.json(),Channel.class);
        // Also reauthorize stored response and current resource on replay; no old scope leak.
        manage(c,historic);
        manage(c,existing(c,historic.id(),true));
        return r;
    }
    public Receipt create(Create raw,String key) {
        return boundary("POST /channels",c->{
            if(!c.scope.has("channel.read")||!c.scope.has("channel.manage"))throw forbidden();
            Create input=ChannelInput.create(raw); validateTarget(c,input.teamIds(),input.ownerUserId());
            return recorded(c,"POST /channels","POST","/api/v1/channels",key,input,201,ignored->{
                Instant now=clock.instant();
                Channel ch=new Channel(UUID.randomUUID(),input.kind(),input.label(),Mode.FAKE,State.ENABLED,
                    input.teamIds(),input.ownerUserId(),0,now,now);
                repo.insert(ch); return ch;
            });
        });
    }
    public Receipt patch(UUID id,Patch raw,String key) {
        return boundary("PATCH /channels/{id}",c->{
            Channel old=existing(c,id,true); manage(c,old); if(old.mode()!=Mode.FAKE)throw failure(409,"CHANNEL_MODE_UNSUPPORTED");
            Patch input=ChannelInput.patch(raw);
            List<UUID> teams=input.teamIds()==null?old.teamIds():input.teamIds();
            validateTarget(c,teams,old.ownerUserId());
            return recorded(c,"PATCH /channels/{id}","PATCH","/api/v1/channels/"+id,key,input,200,ignored->{
                if(old.version()!=input.expectedVersion())throw failure(409,"VERSION_CONFLICT");
                Channel ch=new Channel(id,old.kind(),input.label()==null?old.label():input.label(),old.mode(),
                    input.state()==null?old.state():input.state(),teams,old.ownerUserId(),old.version()+1,
                    old.createdAt(),clock.instant());
                repo.update(ch); return ch;
            });
        });
    }
}

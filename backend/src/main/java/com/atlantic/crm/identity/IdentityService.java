package com.atlantic.crm.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static com.atlantic.crm.identity.IdentityDtos.*;
import static com.atlantic.crm.identity.IdentityPorts.*;

/** Explicitly composed by a future integration task; never installs datasource or auth. */
public final class IdentityService {
    private final JpaIdentityRepository repo;
    private final Sessions sessions;
    private final Idempotency receipts;
    private final Audit audit;
    private final IdentityCursor cursor;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final TransactionTemplate independent;

    public IdentityService(JpaIdentityRepository repo,Sessions sessions,Idempotency receipts,Audit audit,
                           IdentityCursor cursor,Clock clock,ObjectMapper json,PlatformTransactionManager manager) {
        this.repo=Objects.requireNonNull(repo); this.sessions=Objects.requireNonNull(sessions);
        this.receipts=Objects.requireNonNull(receipts); this.audit=Objects.requireNonNull(audit);
        this.cursor=Objects.requireNonNull(cursor); this.clock=Objects.requireNonNull(clock);
        this.json=Objects.requireNonNull(json); Objects.requireNonNull(manager);
        tx=new TransactionTemplate(manager); tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager); independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private RoleEntity authorize(Principal p,String capability,UUID target) {
        UserEntity actor;
        try { actor=repo.user(p.userId()); } catch(IdentityException e) {
            if(e.status()==404) throw IdentityException.unauthenticated(); throw e;
        }
        RoleEntity role=repo.activeRole(actor.id);
        if(actor.status!=UserStatus.ACTIVE||actor.authzVersion!=p.authzVersion()||role==null
                ||actor.passwordHash==null||!actor.passwordHash.startsWith("$argon2id$")) throw IdentityException.unauthenticated();
        // Only the approved global Master administration baseline. No conditional commercial grants.
        if(!"MASTER".equals(role.code)) throw target==null?IdentityException.forbidden():IdentityException.missing();
        if(!repo.permissionCodes(role.id).contains(capability)) throw IdentityException.forbidden();
        return role;
    }
    private Principal principal(AtomicReference<Principal> actor) {
        Principal p=sessions.current();
        if(p==null||p.userId()==null) throw IdentityException.unauthenticated();
        actor.set(p);
        repo.lockMaster(); // Same invariant lock for all identity writes (and consistent admin reads).
        Principal checked=sessions.current();
        if(!p.equals(checked)) throw IdentityException.unauthenticated();
        return p;
    }
    private <T> T boundary(String action,String type,Function<Principal,T> work) {
        return boundary(action,type,(p,correlation)->work.apply(p));
    }
    private <T> T boundary(String action,String type,BiFunction<Principal,UUID,T> work) {
        AtomicReference<Principal> actor=new AtomicReference<>();
        UUID correlation=UUID.randomUUID();
        try {
            return tx.execute(status->work.apply(principal(actor),correlation));
        } catch(RuntimeException ex) {
            IdentityException safe=safeFailure(ex);
            // tx.execute has rolled back before this independent audit transaction.
            try {
                independent.executeWithoutResult(status->audit.deniedOrFailed(new Event(
                    actor.get()==null?null:actor.get().userId(),action,type,null,
                    safe.status()==401||safe.status()==403||safe.status()==404||safe.status()==409?"DENIED":"FAILURE",
                    safe.code(),correlation,clock.instant(),Map.of())));
            } catch(RuntimeException auditFailure) {
                System.getLogger(IdentityService.class.getName()).log(System.Logger.Level.ERROR,
                    "Identity audit failed; correlation="+correlation);
                throw IdentityException.unavailable();
            }
            throw safe;
        }
    }
    private static IdentityException safeFailure(RuntimeException ex) {
        if(ex instanceof IdentityException e) return e;
        for(Throwable t=ex;t!=null;t=t.getCause()) {
            if(t instanceof java.sql.SQLException sql&&sql.getSQLState()!=null&&Set.of("23505","23503","40001","40P01").contains(sql.getSQLState()))
                return IdentityException.conflict("PERSISTENCE_CONFLICT");
            if(t instanceof jakarta.persistence.OptimisticLockException) return IdentityException.conflict("VERSION_CONFLICT");
        }
        return IdentityException.unavailable();
    }
    private record Effect(UUID targetId,Receipt receipt) {}
    private Effect result(UUID targetId,int status,Object body) {
        return new Effect(targetId,new Receipt(status,body==null?null:json.writeValueAsString(body)));
    }
    private String hash(Object value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private Receipt mutate(String capability,String method,String route,String type,UUID target,String key,
                           Object input,Consumer<Principal> reauthorize,Function<Principal,Effect> effect) {
        String action=method+" "+route.replaceAll("(?i)[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}","{id}");
        return boundary(action,type,(p,correlation)->{
            authorize(p,capability,target);
            reauthorize.accept(p); // Current resource and extra capabilities BEFORE receipt lookup, even for replay.
            String validKey=IdentityInput.key(key);
            return receipts.execute(new Key(p.userId(),method,route,validKey),hash(input),clock.instant(),()->{
                Effect r=effect.apply(p);
                repo.flush();
                audit.success(new Event(p.userId(),action,type,r.targetId(),"SUCCESS",
                    input instanceof RevokeSessions?"ADMIN_REVOKE":null,correlation,clock.instant(),
                    input instanceof RevokeSessions revoke?Map.of("reason",revoke.reason()):Map.of()));
                return r.receipt();
            });
        });
    }
    private static void expect(long supplied,long actual) {
        if(supplied!=actual) throw IdentityException.conflict("VERSION_CONFLICT");
    }
    private void touch(UserEntity u,Instant now) { u.version++; u.updatedAt=now; }
    private void invalidate(UserEntity u,String reason,Instant now) {
        u.authzVersion++;
        sessions.revokeAll(u.id,reason,now);
    }
    private void protectLastMaster(UserEntity u) {
        RoleEntity role=repo.activeRole(u.id);
        if(u.status==UserStatus.ACTIVE&&role!=null&&"MASTER".equals(role.code)) {
            if(!repo.permissionCodes(role.id).containsAll(List.of("identity.user.manage","identity.role.assign")))
                throw IdentityException.conflict("MASTER_CATALOG_INVALID");
            if(repo.activeMasters(role.id)<=1) throw IdentityException.conflict("LAST_MASTER");
        }
    }
    private void linkRole(UserEntity u,RoleEntity role,UUID actor,Instant now) {
        List<UserRoleEntity> links=repo.roleLinks(u.id);
        if(links.size()>1) throw IdentityException.unavailable();
        if(links.size()==1&&links.getFirst().roleId.equals(role.id)) return;
        for(UserRoleEntity l:links) { l.revokedAt=now; l.revokedBy=actor; }
        repo.flush(); // Partial unique index checks old link is retired before INSERT.
        UserRoleEntity link=new UserRoleEntity(); link.id=UUID.randomUUID(); link.userId=u.id;
        link.roleId=role.id; link.grantedAt=now; link.grantedBy=actor; repo.persist(link);
    }
    private void join(UUID userId,UUID teamId,UUID actor,Instant now) {
        TeamMemberEntity m=new TeamMemberEntity(); m.id=UUID.randomUUID(); m.userId=userId;
        m.teamId=teamId; m.joinedBy=actor; m.joinedAt=now; repo.persist(m);
    }
    private static <E,V> Page<V> page(List<E> rows,int limit,String scope,IdentityCursor cursor,
                                    Function<E,UUID> id,Function<E,V> view) {
        List<E> selected=rows.subList(0,Math.min(rows.size(),limit));
        String next=rows.size()>limit?cursor.encode(scope,id.apply(selected.getLast())):null;
        return new Page<>(selected.stream().map(view).toList(),next);
    }
    private String scope(Principal p,String route,Object filter) {
        return p.userId()+"|"+p.authzVersion()+"|"+route+"|"+hash(filter);
    }
    public Page<UserView> users(UserFilter f) {
        return boundary("GET /users","USER",p->{
            authorize(p,"identity.user.read",null);
            if(f.teamId()!=null) { authorize(p,"identity.team.read",f.teamId()); repo.team(f.teamId()); }
            String scope=scope(p,"/users",new UserFilter(f.status(),f.teamId(),f.q(),f.limit(),null));
            return page(repo.users(f,cursor.decode(scope,f.cursor())),f.limit(),scope,cursor,u->u.id,repo::view);
        });
    }
    public UserView user(UUID id) {
        return boundary("GET /users/{id}","USER",p->{authorize(p,"identity.user.read",id); return repo.view(repo.user(id));});
    }
    public List<RoleView> roles() {
        return boundary("GET /roles","ROLE",p->{authorize(p,"identity.role.read",null); return repo.roles();});
    }
    public Page<TeamView> teams(int limit,String token) {
        return boundary("GET /teams","TEAM",p->{authorize(p,"identity.team.read",null); IdentityInput.limit(limit);
            String scope=scope(p,"/teams",limit); return page(repo.teams(limit,cursor.decode(scope,token)),limit,scope,cursor,t->t.id,repo::view);});
    }
    public Page<SellerView> sellers(int limit,String token) {
        return boundary("GET /sellers","SELLER",p->{authorize(p,"identity.seller.read",null); IdentityInput.limit(limit);
            String scope=scope(p,"/sellers",limit); return page(repo.sellers(limit,cursor.decode(scope,token)),limit,scope,cursor,s->s.id,repo::view);});
    }

    public Receipt createUser(CreateUser input,String key) {
        return mutate("identity.user.manage","POST","/api/v1/users","USER",null,key,input,p->{
            if(input.roleCode()!=null) authorize(p,"identity.role.assign",null);
            if(!input.teamIds().isEmpty()) authorize(p,"identity.team.manage",null);
            input.teamIds().forEach(repo::team);
        },p->{
            if(input.teamIds().size()>1) throw IdentityException.conflict("MULTI_TEAM_PENDING");
            if(repo.emailExists(input.email())) throw IdentityException.conflict("EMAIL_EXISTS");
            Instant now=clock.instant();
            UserEntity u=new UserEntity(); u.id=UUID.randomUUID(); u.name=input.name(); u.email=input.email();
            u.emailNormalized=input.email(); u.status=UserStatus.PENDING_ACTIVATION; u.createdAt=now; u.updatedAt=now;
            repo.persist(u);
            if(input.roleCode()!=null) linkRole(u,repo.role(input.roleCode()),p.userId(),now);
            for(UUID id:input.teamIds()) {
                TeamEntity t=repo.team(id); if(!t.active) throw IdentityException.conflict("TEAM_INACTIVE");
                join(u.id,id,p.userId(),now); t.version++; t.updatedAt=now;
            }
            repo.flush(); return result(u.id,201,repo.view(u));
        });
    }
    public Receipt patchUser(UUID id,PatchUser input,String key) {
        return mutate("identity.user.manage","PATCH","/api/v1/users/"+id,"USER",id,key,input,p->repo.user(id),p->{
            UserEntity u=repo.lockUser(id); expect(input.expectedVersion(),u.version); Instant now=clock.instant();
            if(input.status()!=null) {
                UserStatus next=input.status();
                if(next==UserStatus.ACTIVE) throw IdentityException.conflict("PROVISIONING_REQUIRED");
                if(next!=u.status) {
                    if(next==UserStatus.DISABLED) { protectLastMaster(u); u.status=next; u.disabledAt=now;
                        u.passwordHash=null; invalidate(u,"USER_DISABLED",now); }
                    else if(u.status==UserStatus.DISABLED&&next==UserStatus.PENDING_ACTIVATION) {
                        u.status=next; u.disabledAt=null; u.passwordHash=null; invalidate(u,"USER_REPROVISION",now);
                    } else throw IdentityException.conflict("INVALID_TRANSITION");
                }
            }
            if(input.name()!=null) u.name=input.name();
            touch(u,now); repo.flush(); return result(id,200,repo.view(u));
        });
    }
    public Receipt assignRole(UUID id,AssignRole input,String key) {
        return mutate("identity.role.assign","PUT","/api/v1/users/"+id+"/role","USER",id,key,input,p->repo.user(id),p->{
            UserEntity u=repo.lockUser(id); expect(input.expectedVersion(),u.version);
            RoleEntity role=repo.role(input.roleCode()); RoleEntity previous=repo.activeRole(id); Instant now=clock.instant();
            if(previous==null||!previous.id.equals(role.id)) {
                if(!"MASTER".equals(role.code)) protectLastMaster(u);
                linkRole(u,role,p.userId(),now); invalidate(u,"ROLE_CHANGED",now);
            }
            touch(u,now); repo.flush(); return result(id,200,repo.view(u));
        });
    }
    public Receipt createTeam(CreateTeam input,String key) {
        return mutate("identity.team.manage","POST","/api/v1/teams","TEAM",null,key,input,p->{},p->{
            Instant now=clock.instant(); TeamEntity t=new TeamEntity(); t.id=UUID.randomUUID(); t.name=input.name();
            t.active=true; t.createdAt=now; t.updatedAt=now; repo.persist(t); return result(t.id,201,repo.view(t));
        });
    }
    public Receipt patchTeam(UUID id,PatchTeam input,String key) {
        return mutate("identity.team.manage","PATCH","/api/v1/teams/"+id,"TEAM",id,key,input,p->repo.team(id),p->{
            TeamEntity t=repo.team(id); expect(input.expectedVersion(),t.version); Instant now=clock.instant();
            if(input.active()!=null&&t.active!=input.active()) {
                t.active=input.active();
                for(TeamMemberEntity m:repo.members(id)) {
                    UserEntity u=repo.lockUser(m.userId); invalidate(u,"TEAM_STATE_CHANGED",now); touch(u,now);
                }
            }
            if(input.name()!=null) t.name=input.name(); t.version++; t.updatedAt=now; return result(id,200,repo.view(t));
        });
    }
    public Receipt setMembers(UUID id,SetMembers input,String key) {
        return mutate("identity.team.manage","PUT","/api/v1/teams/"+id+"/members","TEAM",id,key,input,p->{
            repo.team(id); authorize(p,"identity.user.read",null); input.userIds().forEach(repo::user);
        },p->{
            TeamEntity t=repo.team(id); expect(input.expectedVersion(),t.version); Instant now=clock.instant();
            Map<UUID,TeamMemberEntity> previous=new HashMap<>(); for(TeamMemberEntity m:repo.members(id)) previous.put(m.userId,m);
            for(UUID userId:input.userIds()) if(!previous.containsKey(userId)) {
                if(!t.active) throw IdentityException.conflict("TEAM_INACTIVE");
                UserEntity u=repo.lockUser(userId);
                if(repo.memberships(userId).stream().anyMatch(m->!m.teamId.equals(id))) throw IdentityException.conflict("MULTI_TEAM_PENDING");
                join(userId,id,p.userId(),now); invalidate(u,"TEAM_MEMBERSHIP_CHANGED",now); touch(u,now);
            }
            for(TeamMemberEntity m:previous.values()) if(!input.userIds().contains(m.userId)) {
                m.leftAt=now; UserEntity u=repo.lockUser(m.userId); invalidate(u,"TEAM_MEMBERSHIP_CHANGED",now); touch(u,now);
            }
            t.version++; t.updatedAt=now; repo.flush(); return result(id,200,repo.view(t));
        });
    }
    public Receipt createSeller(CreateSeller input,String key) {
        return mutate("identity.seller.manage","POST","/api/v1/sellers","SELLER",null,key,input,p->{
            authorize(p,"identity.user.read",input.userId()); repo.user(input.userId());
        },p->{
            if(repo.sellerExists(input.userId())) throw IdentityException.conflict("SELLER_EXISTS");
            SellerProfileEntity s=new SellerProfileEntity(); s.id=UUID.randomUUID(); s.userId=input.userId();
            s.type=input.type(); s.active=false; s.routingStatus=defaultRouting(s.type);
            s.createdAt=clock.instant(); s.updatedAt=s.createdAt; repo.persist(s); return result(s.id,201,repo.view(s));
        });
    }
    public Receipt patchSeller(UUID id,PatchSeller input,String key) {
        return mutate("identity.seller.manage","PATCH","/api/v1/sellers/"+id,"SELLER",id,key,input,p->repo.seller(id),p->{
            SellerProfileEntity s=repo.seller(id); expect(input.expectedVersion(),s.version);
            if(input.routingStatus()==RoutingStatus.PARTICIPATING) throw IdentityException.conflict("ROUTING_POLICY_PENDING");
            Instant now=clock.instant();
            if(input.type()!=null&&input.type()!=s.type) { s.type=input.type(); s.routingStatus=defaultRouting(s.type); }
            if(input.active()!=null) s.active=input.active();
            if(input.routingStatus()!=null) s.routingStatus=input.routingStatus();
            s.version++; s.updatedAt=now; UserEntity u=repo.lockUser(s.userId); invalidate(u,"SELLER_CHANGED",now); touch(u,now);
            return result(id,200,repo.view(s));
        });
    }
    private static RoutingStatus defaultRouting(SellerType type) {
        return type==SellerType.INTERNAL?RoutingStatus.PAUSED:RoutingStatus.NOT_APPLICABLE;
    }
    public Receipt revokeSessions(UUID id,RevokeSessions input,String key) {
        return mutate("session.other.revoke","POST","/api/v1/users/"+id+"/sessions/revoke","USER",id,key,input,p->repo.user(id),p->{
            UserEntity u=repo.lockUser(id); invalidate(u,"ADMIN_REVOKE",clock.instant()); return result(id,204,null);
        });
    }
}

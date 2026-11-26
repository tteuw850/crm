package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.util.*;
import static com.atlantic.crm.identity.IdentityDtos.*;

/** Construct with a transaction-bound EntityManager; no component registration or datasource creation. */
public final class JpaIdentityRepository {
    private final EntityManager em;
    public JpaIdentityRepository(EntityManager em) { this.em=Objects.requireNonNull(em); }
    static final List<Class<?>> ENTITIES=List.of(UserEntity.class,RoleEntity.class,PermissionEntity.class,
            UserRoleEntity.class,RolePermissionEntity.class,TeamEntity.class,TeamMemberEntity.class,SellerProfileEntity.class);
    public static List<Class<?>> entityTypes() { return ENTITIES; }

    void persist(Object o) { em.persist(o); }
    void flush() { em.flush(); }
    <T> T find(Class<T> type,UUID id) {
        T value=em.find(type,id); if(value==null) throw IdentityException.missing(); return value;
    }
    UserEntity user(UUID id) { return find(UserEntity.class,id); }
    TeamEntity team(UUID id) { return find(TeamEntity.class,id); }
    SellerProfileEntity seller(UUID id) { return find(SellerProfileEntity.class,id); }
    UserEntity lockUser(UUID id) {
        UserEntity u=em.find(UserEntity.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(u==null) throw IdentityException.missing(); return u;
    }
    /** Shared invariant lock: future provisioning/catalog writers must acquire this exact MASTER role row first. */
    public void lockMasterInvariant() { lockMaster(); }
    RoleEntity lockMaster() {
        List<RoleEntity> rows=em.createQuery("select r from RoleEntity r where r.code='MASTER'",RoleEntity.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        if(rows.size()!=1||!rows.getFirst().active) throw IdentityException.unavailable();
        return rows.getFirst();
    }
    RoleEntity role(RoleCode code) {
        List<RoleEntity> rows=em.createQuery("select r from RoleEntity r where r.code=:code and r.active=true",RoleEntity.class)
                .setParameter("code",code.name()).getResultList();
        if(rows.size()!=1) throw IdentityException.bad(); return rows.getFirst();
    }
    List<UserRoleEntity> roleLinks(UUID userId) {
        return em.createQuery("select r from UserRoleEntity r where r.userId=:id and r.revokedAt is null",UserRoleEntity.class)
                .setParameter("id",userId).getResultList();
    }
    RoleEntity activeRole(UUID userId) {
        List<UserRoleEntity> links=roleLinks(userId);
        if(links.size()!=1) return null;
        RoleEntity r=em.find(RoleEntity.class,links.getFirst().roleId);
        return r!=null&&r.active?r:null;
    }
    List<String> permissionCodes(UUID roleId) {
        return em.createQuery("select p.code from PermissionEntity p, RolePermissionEntity rp where rp.roleId=:id and rp.permissionId=p.id and rp.revokedAt is null order by p.code",String.class)
                .setParameter("id",roleId).getResultList();
    }
    List<RoleView> roles() {
        return em.createQuery("select r from RoleEntity r where r.active=true order by r.code",RoleEntity.class).getResultList()
                .stream().map(r->new RoleView(r.code,r.name,List.copyOf(permissionCodes(r.id)))).toList();
    }
    boolean emailExists(String email) {
        return em.createQuery("select count(u) from UserEntity u where u.emailNormalized=:email",Long.class)
                .setParameter("email",email).getSingleResult()>0;
    }
    boolean sellerExists(UUID userId) {
        return em.createQuery("select count(s) from SellerProfileEntity s where s.userId=:id",Long.class)
                .setParameter("id",userId).getSingleResult()>0;
    }
    long activeMasters(UUID roleId) {
        return em.createQuery("select count(u) from UserEntity u, UserRoleEntity ur where ur.userId=u.id and ur.roleId=:id and ur.revokedAt is null and u.status=:active and u.passwordHash like :hash and (select count(x) from UserRoleEntity x where x.userId=u.id and x.revokedAt is null)=1",Long.class)
                .setParameter("id",roleId).setParameter("active",UserStatus.ACTIVE).setParameter("hash","$argon2id$%").getSingleResult();
    }
    List<TeamMemberEntity> members(UUID teamId) {
        return em.createQuery("select m from TeamMemberEntity m where m.teamId=:id and m.leftAt is null",TeamMemberEntity.class)
                .setParameter("id",teamId).getResultList();
    }
    List<TeamMemberEntity> memberships(UUID userId) {
        return em.createQuery("select m from TeamMemberEntity m where m.userId=:id and m.leftAt is null",TeamMemberEntity.class)
                .setParameter("id",userId).getResultList();
    }
    UserView view(UserEntity u) {
        RoleEntity role=activeRole(u.id);
        if(u.status==UserStatus.ACTIVE&&(role==null||u.passwordHash==null||!u.passwordHash.startsWith("$argon2id$")))
            throw IdentityException.unavailable();
        List<UUID> teams=memberships(u.id).stream().map(m->m.teamId).sorted(Comparator.comparing(UUID::toString)).toList();
        return new UserView(u.id,u.name,u.email,u.status,role==null?null:role.code,teams,u.version,u.createdAt,u.updatedAt);
    }
    TeamView view(TeamEntity t) { return new TeamView(t.id,t.name,t.active,t.version); }
    SellerView view(SellerProfileEntity s) { return new SellerView(s.id,s.userId,s.type,s.active,s.routingStatus,s.version); }
    List<UserEntity> users(UserFilter f,UUID after) {
        String jpql="select u from UserEntity u where 1=1";
        if(f.status()!=null) jpql+=" and u.status=:status";
        if(f.teamId()!=null) jpql+=" and exists (select m.id from TeamMemberEntity m where m.userId=u.id and m.teamId=:team and m.leftAt is null)";
        if(f.q()!=null&&!f.q().isEmpty()) jpql+=" and (locate(:q,lower(u.name))>0 or locate(:q,u.emailNormalized)>0)";
        if(after!=null) jpql+=" and u.id>:after";
        TypedQuery<UserEntity> q=em.createQuery(jpql+" order by u.id",UserEntity.class);
        if(f.status()!=null) q.setParameter("status",f.status());
        if(f.teamId()!=null) q.setParameter("team",f.teamId());
        if(f.q()!=null&&!f.q().isEmpty()) q.setParameter("q",f.q());
        if(after!=null) q.setParameter("after",after);
        return q.setMaxResults(f.limit()+1).getResultList();
    }
    List<TeamEntity> teams(int limit,UUID after) {
        TypedQuery<TeamEntity> q=em.createQuery("select t from TeamEntity t"+(after==null?"":" where t.id>:after")+" order by t.id",TeamEntity.class);
        if(after!=null) q.setParameter("after",after); return q.setMaxResults(limit+1).getResultList();
    }
    List<SellerProfileEntity> sellers(int limit,UUID after) {
        TypedQuery<SellerProfileEntity> q=em.createQuery("select s from SellerProfileEntity s"+(after==null?"":" where s.id>:after")+" order by s.id",SellerProfileEntity.class);
        if(after!=null) q.setParameter("after",after); return q.setMaxResults(limit+1).getResultList();
    }
}

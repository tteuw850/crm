package com.atlantic.crm.security;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.security.CommercialPermissions.*;

/** Resolve a trusted principal and persisted grants under the shared identity lock.
 * Must execute in the same transaction as the protected operation. */
public final class CommercialAccess {
    private final JdbcTemplate jdbc;
    private final Sessions sessions;
    public CommercialAccess(JdbcTemplate jdbc,Sessions sessions){
        this.jdbc=Objects.requireNonNull(jdbc);this.sessions=Objects.requireNonNull(sessions);
    }
    public record Actor(UUID id,long version,String role,Set<UUID> teams,Set<String> capabilities){
        public Actor {teams=Set.copyOf(teams);capabilities=Set.copyOf(capabilities);}
        public boolean has(String cap){return effective(role,cap,capabilities,teams.size());}
        public Scope require(String cap){
            if(!has(cap))throw new IdentityException(403,"FORBIDDEN");
            return ceiling(role,cap).orElseThrow();
        }
        public boolean visible(String cap,UUID owner,UUID team){
            return has(cap)&&CommercialPermissions.visible(ceiling(role,cap).orElseThrow(),id,teams,owner,team);
        }
    }
    public Actor resolve(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("COMMERCIAL_TRANSACTION_REQUIRED");
        var before=sessions.current();
        if(before==null)throw new IdentityException(401,"SESSION_REQUIRED");
        if(jdbc.queryForList("select id from roles where code='MASTER' and active for update",UUID.class).size()!=1)
            throw new IdentityException(503,"IDENTITY_DEPENDENCY_UNAVAILABLE");
        if(jdbc.queryForList("select id from users where id=? for update",UUID.class,before.userId()).size()!=1||
            !before.equals(sessions.current()))throw new IdentityException(401,"SESSION_REQUIRED");
        var roles=jdbc.queryForList("""
            select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active
            where u.id=? and u.status='ACTIVE' and u.authz_version=?
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
            """,String.class,before.userId(),before.authzVersion());
        if(roles.size()!=1||!Set.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL").contains(roles.getFirst()))
            throw new IdentityException(401,"SESSION_REQUIRED");
        var teams=Set.copyOf(jdbc.queryForList("""
            select t.id from teams t join team_members m on m.team_id=t.id
            where m.user_id=? and m.left_at is null and t.active
            """,UUID.class,before.userId()));
        var caps=Set.copyOf(jdbc.queryForList("""
            select p.code from permissions p join role_permissions rp on rp.permission_id=p.id and rp.revoked_at is null
            join roles r on r.id=rp.role_id and r.active where r.code=?
            """,String.class,roles.getFirst()));
        return new Actor(before.userId(),before.authzVersion(),roles.getFirst(),teams,caps);
    }
    public boolean customerVisible(Actor actor,UUID customer,String additional){
        if(!actor.has("customer.read")||!actor.has(additional)||customer==null)return false;
        var rows=jdbc.query("select owner_user_id,team_id from customers where id=? and active for update",
            (r,n)->actor.visible("customer.read",r.getObject(1,UUID.class),r.getObject(2,UUID.class))&&
                actor.visible(additional,r.getObject(1,UUID.class),r.getObject(2,UUID.class)),customer);
        return rows.size()==1&&rows.getFirst();
    }
    public Set<UUID> activeTeams(Actor actor,String cap){
        if(actor.require(cap)!=Scope.GLOBAL)throw new IdentityException(403,"FORBIDDEN");
        return Set.copyOf(jdbc.queryForList("select id from teams where active order by id",UUID.class));
    }
}


package com.atlantic.crm.channel;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Read-only identity projection. Explicit policy supplied by composition; never seed grants. */
public final class JdbcChannelAccess implements ChannelAccess {
    @FunctionalInterface
    public interface ApprovedGrants {
        Scope forPrincipal(Principal principal, Set<String> catalog, Set<UUID> activeTeams);
    }
    private final JdbcTemplate jdbc;
    private final ApprovedGrants grants;
    private final boolean attendanceGlobal;
    public JdbcChannelAccess(JdbcTemplate jdbc, ApprovedGrants grants) {
        this(jdbc,grants,false);
    }
    private JdbcChannelAccess(JdbcTemplate jdbc,ApprovedGrants grants,boolean attendanceGlobal){
        this.jdbc=Objects.requireNonNull(jdbc); this.grants=Objects.requireNonNull(grants); this.attendanceGlobal=attendanceGlobal;
    }
    /** Only for the approved attendance read projection; never a generic membership bypass. */
    public static JdbcChannelAccess forAttendance(JdbcTemplate jdbc,ApprovedGrants grants){
        return new JdbcChannelAccess(jdbc,grants,true);
    }
    private void requireTransaction() {
        if(!TransactionSynchronizationManager.isActualTransactionActive() ||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("Identity projection requires shared transaction");
    }
    @Override public Scope lockAndResolve(Principal p) {
        requireTransaction();
        if(p==null||p.userId()==null||p.authzVersion()<0)throw new IdentityException(401,"SESSION_REQUIRED");
        var masters=jdbc.queryForList("select id from roles where code='MASTER' and active=true for update",UUID.class);
        if(masters.size()!=1) throw new IdentityException(503,"IDENTITY_DEPENDENCY_UNAVAILABLE");
        if(jdbc.queryForList("select id from users where id=? for update",UUID.class,p.userId()).size()!=1)throw new IdentityException(401,"SESSION_REQUIRED");
        var roles=jdbc.queryForList("""
            select r.id from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active
            where u.id=? and u.status='ACTIVE' and u.authz_version=? and u.password_hash like '$argon2id$%'
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
            """,UUID.class,p.userId(),p.authzVersion());
        if(roles.size()!=1)throw new IdentityException(401,"SESSION_REQUIRED");
        Set<String> caps=Set.copyOf(jdbc.queryForList("""
            select p.code from permissions p join role_permissions rp on rp.permission_id=p.id
            where rp.role_id=? and rp.revoked_at is null
            """,String.class,roles.getFirst()));
        Set<UUID> teams=Set.copyOf(jdbc.queryForList("""
            select t.id from teams t join team_members m on m.team_id=t.id
            where t.active and m.user_id=? and m.left_at is null
            """,UUID.class,p.userId()));
        if(attendanceGlobal && roles.getFirst().equals(masters.getFirst()) &&
            caps.containsAll(Set.of("channel.read","conversation.read"))){
            teams=Set.copyOf(jdbc.queryForList("select id from teams where active",UUID.class));
        }
        Scope result=Objects.requireNonNull(grants.forPrincipal(p,caps,teams));
        if(!caps.containsAll(result.capabilities()) || !teams.containsAll(result.teamIds()))
            throw new IdentityException(503,"INVALID_CHANNEL_POLICY");
        return result;
    }
    @Override public boolean eligibleOwner(UUID owner,List<UUID> teams) {
        requireTransaction();
        if(owner==null||teams.isEmpty())return false;
        Boolean ok=jdbc.queryForObject("""
            select exists(select 1 from users u join seller_profiles s on s.user_id=u.id and s.active
            join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active
            where u.id=? and u.status='ACTIVE' and u.password_hash like '$argon2id$%'
            and r.code in ('SELLER_INTERNAL','SELLER_EXTERNAL')
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1)
            """,Boolean.class,owner);
        if(!Boolean.TRUE.equals(ok))return false;
        Set<UUID> active=Set.copyOf(jdbc.queryForList("""
            select t.id from teams t join team_members m on m.team_id=t.id
            where t.active and m.user_id=? and m.left_at is null
            """,UUID.class,owner));
        return active.size()==1&&teams.size()==1&&active.containsAll(teams);
    }
}

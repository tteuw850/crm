package com.atlantic.crm.conversation;

import com.atlantic.crm.identity.IdentityPorts.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Candidate persistence reader only. No migration or grant-management endpoint.
 * Grants bind grantee, channel and owner at grant time; an owner change invalidates them.
 * Writers must share the identity invariant lock and audit changes. */
public final class JdbcPersonalChannelGrants implements AttendanceReadAccess.PersonalGrants {
    private final JdbcTemplate jdbc;
    public JdbcPersonalChannelGrants(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    private record Active(UUID channel,UUID grant){}
    private List<Active> active(Principal principal){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("PERSONAL_GRANT_TRANSACTION_REQUIRED");
        if(principal==null||principal.userId()==null||principal.authzVersion()<0)return List.of();
        return jdbc.query("""
            select g.channel_id,g.id from attendance_personal_grants g
            join channels c on c.id=g.channel_id and c.owner_user_id=g.owner_user_id
            join users u on u.id=g.grantee_user_id
            where g.grantee_user_id=? and g.revoked_at is null
            and u.status='ACTIVE' and u.authz_version=?
            and c.kind='WHATSAPP_PERSONAL' and c.mode='FAKE'
            for share of g,c
            """,(r,n)->new Active(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),principal.userId(),principal.authzVersion());
    }
    @Override public Set<UUID> channels(Principal p){return Set.copyOf(active(p).stream().map(Active::channel).toList());}
    @Override public String binding(Principal p){return active(p).stream().map(x->x.channel()+":"+x.grant()).sorted().toList().toString();}
}

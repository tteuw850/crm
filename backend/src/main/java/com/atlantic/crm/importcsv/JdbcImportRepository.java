package com.atlantic.crm.importcsv;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.importcsv.ImportModel.*;
import static com.atlantic.crm.importcsv.ImportErrors.*;

public final class JdbcImportRepository {
    private final JdbcTemplate jdbc;
    public JdbcImportRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    record Access(UUID userId,long authzVersion,String role,Scope scope,UUID teamId,Set<String> capabilities){
        Access{capabilities=Set.copyOf(capabilities);}
    }
    void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive()||
        !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))throw unavailable();}
    void lockIdentity(UUID user){
        tx();if(jdbc.queryForList("select id from roles where code='MASTER' and active=true for update",UUID.class).size()!=1)throw unavailable();
        if(jdbc.queryForList("select id from users where id=? for update",UUID.class,user).size()!=1)throw unauthorized();
    }
    Access access(UUID user,long authz){
        tx();var roles=jdbc.queryForList("select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null"+
            " join roles r on r.id=ur.role_id and r.active=true where u.id=? and u.status='ACTIVE' and u.authz_version=?"+
            " and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1",String.class,user,authz);
        if(roles.size()!=1)throw unauthorized();String role=roles.getFirst();
        Scope scope=switch(role){case "MASTER"->Scope.GLOBAL;case "SUPERVISOR"->Scope.TEAM;case "SELLER_INTERNAL","SELLER_EXTERNAL"->Scope.OWN;default->throw forbidden();};
        var teams=teams(user);if(teams.size()>1||(scope!=Scope.GLOBAL&&teams.size()!=1))throw forbidden();
        var caps=jdbc.queryForList("select p.code from permissions p join role_permissions rp on rp.permission_id=p.id"+
            " join roles r on r.id=rp.role_id where r.code=? and r.active=true and rp.revoked_at is null",String.class,role);
        return new Access(user,authz,role,scope,teams.isEmpty()?null:teams.getFirst(),new HashSet<>(caps));
    }
    private List<UUID> teams(UUID user){return jdbc.queryForList("select t.id from teams t join team_members tm on tm.team_id=t.id"+
        " where tm.user_id=? and tm.left_at is null and t.active=true order by t.id",UUID.class,user);}
    Access portfolio(Access a,UUID owner){
        tx();if(owner==null||a.scope()==Scope.OWN)throw forbidden();
        var rows=jdbc.queryForList("""
            select t.id from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active join seller_profiles sp on sp.user_id=u.id and sp.active
            join team_members m on m.user_id=u.id and m.left_at is null join teams t on t.id=m.team_id and t.active
            where u.id=? and u.status='ACTIVE' and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL'))
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
            """,UUID.class,owner);
        if(rows.size()!=1||(a.scope()==Scope.TEAM&&!Objects.equals(a.teamId(),rows.getFirst())))throw new com.atlantic.crm.identity.IdentityException(404,"NOT_FOUND");
        return new Access(a.userId(),a.authzVersion(),a.role(),a.scope(),rows.getFirst(),a.capabilities());
    }
    boolean existingPortfolioPhone(Access a,UUID owner,String phone){
        tx();return Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from leads where team_id=? and assignee_id=? and phone=?
            union all select 1 from customers where team_id=? and owner_user_id=? and active and phone=?)
            """,Boolean.class,a.teamId(),owner,phone,a.teamId(),owner,phone));
    }
    Optional<String> portfolioHash(Access a,UUID owner,String phone){
        tx();return jdbc.queryForList("select row_hash from importcsv_portfolio_rows where team_id=? and owner_user_id=? and phone=?",String.class,a.teamId(),owner,phone).stream().findFirst();
    }
    UUID insertPortfolio(Access a,UUID owner,LeadRow row,String hash,UUID batch,Instant now){
        tx();UUID id=UUID.randomUUID();
        jdbc.update("insert into leads(id,name,phone,email,interest,origin,state,team_id,assignee_id,version,created_at,updated_at) values(?,?,?,?,?,?,'WAITING',?,?,0,?,?)",
            id,row.name(),row.phone(),row.email(),row.interest(),row.origin(),a.teamId(),owner,Timestamp.from(now),Timestamp.from(now));
        jdbc.update("insert into importcsv_portfolio_rows(team_id,owner_user_id,principal_id,phone,row_hash,lead_id,batch_id,created_at) values(?,?,?,?,?,?,?,?)",
            a.teamId(),owner,a.userId(),row.phone(),hash,id,batch,Timestamp.from(now));return id;
    }
    Optional<String> priorHash(Access a,String phone){
        tx();return jdbc.queryForList("select row_hash from importcsv_rows where team_id=? and principal_id=? and phone=?",String.class,a.teamId(),a.userId(),phone).stream().findFirst();
    }
    UUID insert(Access a,LeadRow row,String hash,UUID batch,Instant now){
        tx();UUID id=UUID.randomUUID();
        jdbc.update("insert into leads(id,name,phone,email,interest,origin,state,team_id,version,created_at,updated_at) values(?,?,?,?,?,?,'WAITING',?,0,?,?)",
            id,row.name(),row.phone(),row.email(),row.interest(),row.origin(),a.teamId(),Timestamp.from(now),Timestamp.from(now));
        jdbc.update("insert into importcsv_rows(team_id,principal_id,phone,row_hash,lead_id,batch_id,created_at) values(?,?,?,?,?,?,?)",
            a.teamId(),a.userId(),row.phone(),hash,id,batch,Timestamp.from(now));return id;
    }
}

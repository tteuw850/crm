package com.atlantic.crm.auth;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.auth.AuthDtos.*;

/** SQL adapter for the A102 schema; uses existing A103 identity tables read-only except hash rehash.
 * Construct with the same DataSource used by the identity transaction manager. No global registration. */
public final class JdbcAuthRepository {
    private final JdbcTemplate jdbc;
    @FunctionalInterface public interface CandidateProjection { boolean allowed(String role,String capability,int teams); }
    private final CandidateProjection candidate;
    static final Set<String> ROLE_CODES=Set.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL");
    static final Set<String> ADMIN=Set.of("identity.user.read","identity.user.manage","identity.role.read","identity.role.assign",
        "identity.team.read","identity.team.manage","identity.seller.read","identity.seller.manage","session.other.revoke");
    static final Set<String> OWN=Set.of("session.self.read","session.self.revoke");
    private static final String ACCOUNT_COLUMNS="u.id as account_id,u.name,u.email,u.password_hash,u.status,u.authz_version as account_authz,r.id as role_id,r.code as role_code";
    private static final String ROLE_JOIN=" join user_roles ur on ur.user_id=u.id and ur.revoked_at is null join roles r on r.id=ur.role_id and r.active=true";
    private static final String ONE_ROLE=" (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1";
    private static final String SESSION_COLUMNS="s.id as session_id,s.user_id,s.token_hash,s.authz_version,s.created_at,s.last_seen_at,s.idle_expires_at,s.absolute_expires_at,s.revoked_at,s.revoke_reason,s.token_version";
    public JdbcAuthRepository(JdbcTemplate jdbc) { this(jdbc,(role,cap,teams)->false); }
    public JdbcAuthRepository(JdbcTemplate jdbc,CandidateProjection candidate) {this.jdbc=Objects.requireNonNull(jdbc);this.candidate=Objects.requireNonNull(candidate);}
    record Account(UUID id,String name,String email,String passwordHash,String status,long authzVersion,UUID roleId,String roleCode) {
        boolean active() { return "ACTIVE".equals(status)&&ROLE_CODES.contains(roleCode)&&Argon2idPasswords.accepted(passwordHash); }
        @Override public String toString() { return "Account[redacted]"; }
    }
    record Current(Account account,AuthSessionEntity session) {}
    private static Account account(ResultSet rs) throws SQLException {
        return new Account(rs.getObject("account_id",UUID.class),rs.getString("name"),rs.getString("email"),
            rs.getString("password_hash"),rs.getString("status"),rs.getLong("account_authz"),rs.getObject("role_id",UUID.class),rs.getString("role_code"));
    }
    private static Instant instant(ResultSet rs,String name) throws SQLException {
        Timestamp t=rs.getTimestamp(name); return t==null?null:t.toInstant();
    }
    private static AuthSessionEntity session(ResultSet rs) throws SQLException {
        AuthSessionEntity s=new AuthSessionEntity(); s.id=rs.getObject("session_id",UUID.class); s.userId=rs.getObject("user_id",UUID.class);
        s.tokenHash=rs.getBytes("token_hash"); s.authzVersion=rs.getLong("authz_version"); s.createdAt=instant(rs,"created_at");
        s.lastSeenAt=instant(rs,"last_seen_at"); s.idleExpiresAt=instant(rs,"idle_expires_at"); s.absoluteExpiresAt=instant(rs,"absolute_expires_at");
        s.revokedAt=instant(rs,"revoked_at"); s.revokeReason=rs.getString("revoke_reason"); s.tokenVersion=rs.getLong("token_version"); return s;
    }
    private static <T> T one(List<T> rows) { return rows.size()==1?rows.getFirst():null; }
    Account byEmail(String email) {
        return one(jdbc.query("select "+ACCOUNT_COLUMNS+" from users u"+ROLE_JOIN+" where u.email_normalized=? and "+ONE_ROLE,(rs,n)->account(rs),email));
    }
    Account byId(UUID id) {
        return one(jdbc.query("select "+ACCOUNT_COLUMNS+" from users u"+ROLE_JOIN+" where u.id=? and "+ONE_ROLE,(rs,n)->account(rs),id));
    }
    void lockUser(UUID id) {
        requireTx();
        if(jdbc.query("select id from users where id=? for update",(rs,n)->rs.getObject(1,UUID.class),id).size()!=1)
            throw AuthException.unauthorized();
    }
    AuthSessionEntity byHash(byte[] hash) {
        return one(jdbc.query("select "+SESSION_COLUMNS+" from sessions s where s.token_hash=?",(rs,n)->session(rs),hash));
    }
    Current current(byte[] hash,Instant now) {
        Current result=one(jdbc.query("select "+SESSION_COLUMNS+","+ACCOUNT_COLUMNS+
            " from sessions s join users u on u.id=s.user_id"+ROLE_JOIN+
            " where s.token_hash=? and s.revoked_at is null and s.idle_expires_at>? and s.absolute_expires_at>?"+
            " and s.authz_version=u.authz_version and u.status='ACTIVE' and "+ONE_ROLE,
            (rs,n)->new Current(account(rs),session(rs)),hash,ts(now),ts(now)));
        return result!=null&&result.account().active()?result:null;
    }
    List<String> capabilities(Account a) {
        int teamCount=jdbc.queryForObject("select count(distinct t.id) from team_members m join teams t on t.id=m.team_id where m.user_id=? and m.left_at is null and t.active=true",Integer.class,a.id());
        return jdbc.queryForList("select p.code from permissions p join role_permissions rp on p.id=rp.permission_id"+
            " where rp.role_id=? and rp.revoked_at is null order by p.code",String.class,a.roleId()).stream()
            .filter(c->com.atlantic.crm.security.OperationalCatalog.effective(a.roleCode(),c,Set.of(c),teamCount)||candidate.allowed(a.roleCode(),c,teamCount)).distinct().toList();
    }
    SelfView view(Account a) {
        List<UUID> teams=jdbc.query("select t.id from team_members m join teams t on t.id=m.team_id"+
            " where m.user_id=? and m.left_at is null and t.active=true order by t.id",(rs,n)->rs.getObject(1,UUID.class),a.id());
        // Multi-team commercial policy remains unapproved, so do not grant scope by team composition.
        if(teams.size()>1) teams=List.of();
        return new SelfView(a.id(),a.name(),a.email(),a.status(),a.roleCode(),List.copyOf(teams),capabilities(a));
    }
    int liveCount(Account a,Instant now) {
        return Objects.requireNonNull(jdbc.queryForObject("select count(*) from sessions where user_id=? and revoked_at is null"+
            " and authz_version=? and idle_expires_at>? and absolute_expires_at>?",Integer.class,a.id(),a.authzVersion(),ts(now),ts(now)));
    }
    void insert(AuthSessionEntity s) {
        requireTx(); jdbc.update("insert into sessions(id,user_id,token_hash,authz_version,created_at,last_seen_at,idle_expires_at,absolute_expires_at,token_version) values (?,?,?,?,?,?,?,?,?)",
            s.id,s.userId,s.tokenHash,s.authzVersion,ts(s.createdAt),ts(s.lastSeenAt),ts(s.idleExpiresAt),ts(s.absoluteExpiresAt),s.tokenVersion);
    }
    void rehash(Account a,String hash) {
        requireTx();
        if(jdbc.update("update users set password_hash=? where id=? and password_hash=? and authz_version=? and status='ACTIVE'",
                hash,a.id(),a.passwordHash(),a.authzVersion())!=1) throw AuthException.unauthorized();
    }
    boolean rotate(AuthSessionEntity s,byte[] next,Instant now) {
        requireTx(); return jdbc.update("update sessions set token_hash=?,token_version=token_version+1"+
            " where id=? and token_hash=? and token_version=? and revoked_at is null and idle_expires_at>? and absolute_expires_at>?",
            next,s.id,s.tokenHash,s.tokenVersion,ts(now),ts(now))==1;
    }
    boolean activity(AuthSessionEntity s,Instant now,Instant idle) {
        requireTx(); return jdbc.update("update sessions set last_seen_at=greatest(last_seen_at,?),idle_expires_at=least(absolute_expires_at,greatest(idle_expires_at,?))"+
            " where id=? and token_hash=? and token_version=? and revoked_at is null and idle_expires_at>? and absolute_expires_at>?",
            ts(now),ts(idle),s.id,s.tokenHash,s.tokenVersion,ts(now),ts(now))==1;
    }
    boolean revoke(UUID userId,UUID id,String reason,Instant now) {
        requireTx(); return jdbc.update("update sessions set revoked_at=?,revoke_reason=? where user_id=? and id=? and revoked_at is null",
            ts(now),reason,userId,id)==1;
    }
    boolean own(UUID userId,UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from sessions where user_id=? and id=?)",Boolean.class,userId,id));
    }
    void revokeAll(UUID userId,String reason,Instant now) {
        requireTx(); jdbc.update("update sessions set revoked_at=?,revoke_reason=? where user_id=? and revoked_at is null",ts(now),reason,userId);
    }
    List<SessionView> list(UUID userId,UUID currentId) {
        return jdbc.query("select "+SESSION_COLUMNS+" from sessions s where s.user_id=? order by (s.id=?) desc,s.created_at desc,s.id limit 100",
            (rs,n)->{AuthSessionEntity s=session(rs); return new SessionView(s.id,s.createdAt,s.lastSeenAt,s.idleExpiresAt,s.absoluteExpiresAt,s.id.equals(currentId),s.revokedAt);},
            userId,currentId);
    }
    private static Timestamp ts(Instant t) { return Timestamp.from(t); }
    private void requireTx() {
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource()))) throw AuthException.unavailable();
    }
}

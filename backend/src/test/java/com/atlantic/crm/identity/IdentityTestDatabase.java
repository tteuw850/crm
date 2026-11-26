package com.atlantic.crm.identity;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.atlantic.crm.identity.IdentityDtos.*;
import static com.atlantic.crm.identity.IdentityPorts.*;

/** Test-only schema/ports for a disposable PostgreSQL, not production DDL or authentication. */
final class IdentityTestDatabase implements Sessions, Idempotency, Audit {
    final JdbcTemplate jdbc;
    final ThreadLocal<UUID> session = new ThreadLocal<>();
    final AtomicBoolean failSuccess=new AtomicBoolean();
    static final Instant NOW=Instant.parse("2026-11-26T12:00:00Z");
    static final List<String> ADMIN=List.of("identity.user.read","identity.user.manage","identity.role.read",
        "identity.role.assign","identity.team.read","identity.team.manage","identity.seller.read",
        "identity.seller.manage","session.other.revoke");
    IdentityTestDatabase(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    void schema() {
        jdbc.execute("""
            create table users(id uuid primary key,name varchar(120) not null,email varchar(254) not null,
              email_normalized varchar(254) unique not null,password_hash varchar(255),status varchar(50) not null,
              authz_version bigint not null check(authz_version>=0),version bigint not null check(version>=0),
              created_at timestamptz not null,updated_at timestamptz not null,disabled_at timestamptz,
              check(status in ('PENDING_ACTIVATION','ACTIVE','DISABLED')),
              check(status<>'ACTIVE' or (password_hash is not null and password_hash like '$argon2id$%')),
              check(status<>'PENDING_ACTIVATION' or password_hash is null));
            create table roles(id uuid primary key,code varchar(255) unique not null,name varchar(255) not null,
              active boolean not null,version bigint not null,created_at timestamptz not null,updated_at timestamptz not null);
            create table permissions(id uuid primary key,code varchar(255) unique not null,description varchar(255) not null);
            create table user_roles(id uuid primary key,user_id uuid not null references users(id),role_id uuid not null references roles(id),
              granted_at timestamptz not null,revoked_at timestamptz,granted_by uuid references users(id),revoked_by uuid references users(id));
            create unique index one_active_role on user_roles(user_id) where revoked_at is null;
            create table role_permissions(id uuid primary key,role_id uuid not null references roles(id),permission_id uuid not null references permissions(id),
              granted_at timestamptz not null,revoked_at timestamptz);
            create unique index one_active_permission on role_permissions(role_id,permission_id) where revoked_at is null;
            create table teams(id uuid primary key,name varchar(120) not null,active boolean not null,version bigint not null,
              created_at timestamptz not null,updated_at timestamptz not null);
            create table team_members(id uuid primary key,team_id uuid not null references teams(id),user_id uuid not null references users(id),
              joined_at timestamptz not null,left_at timestamptz,joined_by uuid references users(id));
            create unique index one_active_membership on team_members(team_id,user_id) where left_at is null;
            create table seller_profiles(id uuid primary key,user_id uuid unique not null references users(id),type varchar(50) not null,
              active boolean not null,routing_status varchar(50) not null,professional_phone varchar(255),
              version bigint not null,created_at timestamptz not null,updated_at timestamptz not null);
            create table sessions(id uuid primary key,user_id uuid not null references users(id),authz_version bigint not null,revoked_at timestamptz);
            create table audit_events(id uuid primary key,actor_user_id uuid,action varchar(255) not null,target_type varchar(50) not null,
              target_id uuid,outcome varchar(50) not null,reason_code varchar(100),correlation_id uuid not null,created_at timestamptz not null,metadata jsonb not null);
            create table test_receipts(principal_id uuid not null,method varchar(20) not null,route text not null,idem_key varchar(128) not null,
              request_hash varchar(64) not null,status integer,body text,expires_at timestamptz not null,
              primary key(principal_id,method,route,idem_key));
            """);
    }
    void reset() {
        // Only called against the container-provided datasource verified by the test.
        jdbc.execute("truncate test_receipts,audit_events,sessions,team_members,seller_profiles,user_roles,role_permissions,permissions,teams,roles,users");
        session.remove(); failSuccess.set(false);
        for(RoleCode role:RoleCode.values()) jdbc.update("insert into roles values (?,?,?,true,0,?,?)",
            UUID.randomUUID(),role.name(),role.name(),ts(NOW),ts(NOW));
        UUID master=roleId(RoleCode.MASTER);
        for(String code:ADMIN) {
            UUID permission=UUID.randomUUID();
            jdbc.update("insert into permissions values (?,?,?)",permission,code,code);
            jdbc.update("insert into role_permissions values (?,?,?,?,null)",UUID.randomUUID(),master,permission,ts(NOW));
        }
    }
    UUID roleId(RoleCode role) { return jdbc.queryForObject("select id from roles where code=?",UUID.class,role.name()); }
    record Fixture(UUID userId,UUID sessionId) {}
    Fixture fixture(RoleCode role,UserStatus status) {
        UUID user=UUID.randomUUID(), sid=UUID.randomUUID(); String email=user+"@example.test";
        jdbc.update("insert into users values (?,?,?,?,?,?,0,0,?,?,null)",user,"Synthetic user",email,email,
            status==UserStatus.ACTIVE?"$argon2id$synthetic-not-a-credential":null,status.name(),ts(NOW),ts(NOW));
        if(role!=null) jdbc.update("insert into user_roles values (?,?,?,?,null,null,null)",UUID.randomUUID(),user,roleId(role),ts(NOW));
        // Deliberately can seed a stale session for pending/disabled to verify service rechecks status.
        jdbc.update("insert into sessions values (?,?,0,null)",sid,user);
        return new Fixture(user,sid);
    }
    void as(Fixture f) { session.set(f.sessionId()); }
    @Override public Principal current() {
        UUID sid=session.get(); if(sid==null) return null;
        List<Principal> rows=jdbc.query("select user_id,authz_version from sessions where id=? and revoked_at is null",
            (rs,n)->new Principal(rs.getObject(1,UUID.class),rs.getLong(2)),sid);
        return rows.isEmpty()?null:rows.getFirst();
    }
    @Override public void revokeAll(UUID userId,String reason,Instant now) {
        jdbc.update("update sessions set revoked_at=? where user_id=? and revoked_at is null",ts(now),userId);
    }
    @Override public Receipt execute(Key k,String hash,Instant now,Supplier<Receipt> effect) {
        Object[] args={k.principalId(),k.method(),k.route(),k.key()};
        jdbc.update("delete from test_receipts where principal_id=? and method=? and route=? and idem_key=? and expires_at<=?",
            k.principalId(),k.method(),k.route(),k.key(),ts(now));
        int inserted=jdbc.update("insert into test_receipts values (?,?,?,?,?,null,null,?) on conflict do nothing",
            k.principalId(),k.method(),k.route(),k.key(),hash,ts(now.plus(Duration.ofHours(24))));
        if(inserted==0) {
            var old=jdbc.queryForMap("select request_hash,status,body from test_receipts where principal_id=? and method=? and route=? and idem_key=?",args);
            if(!hash.equals(old.get("request_hash"))) throw IdentityException.conflict("IDEMPOTENCY_CONFLICT");
            if(old.get("status")==null) throw IdentityException.conflict("IDEMPOTENCY_PENDING");
            return new Receipt(((Number)old.get("status")).intValue(),(String)old.get("body"));
        }
        Receipt receipt=effect.get();
        jdbc.update("update test_receipts set status=?,body=? where principal_id=? and method=? and route=? and idem_key=?",
            receipt.status(),receipt.json(),k.principalId(),k.method(),k.route(),k.key());
        return receipt;
    }
    @Override public void success(Event e) {
        audit(e); if(failSuccess.getAndSet(false)) throw new IllegalStateException("synthetic rollback");
    }
    @Override public void deniedOrFailed(Event e) { audit(e); }
    private void audit(Event e) {
        jdbc.update("insert into audit_events values (?,?,?,?,?,?,?,?,?,?::jsonb)",UUID.randomUUID(),e.actorId(),e.action(),e.targetType(),
            e.targetId(),e.outcome(),e.reasonCode(),e.correlationId(),ts(e.at()),
            tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(e.protectedMetadata()));
    }
    int count(String sql,Object... args) { return Objects.requireNonNull(jdbc.queryForObject(sql,Integer.class,args)); }
    static Timestamp ts(Instant t) { return Timestamp.from(t); }
}

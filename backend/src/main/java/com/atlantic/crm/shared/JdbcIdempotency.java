package com.atlantic.crm.shared;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/** One transaction for reservation, mutation, success audit and receipt. Never used for auth. */
public final class JdbcIdempotency implements IdentityPorts.Idempotency {
    private final JdbcTemplate jdbc;
    public JdbcIdempotency(JdbcTemplate jdbc) { this.jdbc=Objects.requireNonNull(jdbc); }
    private record Stored(String hash,Integer status,String body) {}
    private static IdentityException conflict(String code) { return new IdentityException(409,code); }
    @Override public IdentityPorts.Receipt execute(IdentityPorts.Key k,String hash,Instant now,Supplier<IdentityPorts.Receipt> effect) {
        TransactionGuard.require(jdbc); Objects.requireNonNull(effect);
        if(k==null||k.principalId()==null||k.method()==null||!Set.of("POST","PATCH","PUT","DELETE").contains(k.method())||
            k.route()==null||!k.route().matches("/api/v1/(users|teams|sellers)(/[0-9a-f-]{36}(/role|/members|/sessions/revoke)?)?")||
            k.key()==null||!k.key().matches("[!-~]{1,128}")||hash==null||!hash.matches("[0-9a-f]{64}")||now==null)
            throw new IdentityException(400,"INVALID_IDEMPOTENCY_INPUT");
        long lock=lockKey(k);
        if(!Boolean.TRUE.equals(jdbc.queryForObject("select pg_try_advisory_xact_lock(?)",Boolean.class,lock)))
            throw conflict("IDEMPOTENCY_PENDING");
        Object[] key={k.principalId(),k.method(),k.route(),k.key()};
        String where=" where principal_id=? and method=? and canonical_route=? and idem_key=?";
        jdbc.update("delete from idempotency_records"+where+" and expires_at<=?",k.principalId(),k.method(),k.route(),k.key(),Timestamp.from(now));
        var old=jdbc.query("select request_hash,response_status,response_body from idempotency_records"+where,
            (rs,n)->new Stored(rs.getString(1),rs.getObject(2,Integer.class),rs.getString(3)),key);
        if(!old.isEmpty()) {
            Stored r=old.getFirst();
            if(!hash.equals(r.hash())) throw conflict("IDEMPOTENCY_CONFLICT");
            if(r.status()==null) throw conflict("IDEMPOTENCY_PENDING");
            return new IdentityPorts.Receipt(r.status(),r.body());
        }
        if(jdbc.update("insert into idempotency_records(principal_id,method,canonical_route,idem_key,request_hash,expires_at)"+
            " values (?,?,?,?,?,?) on conflict do nothing",k.principalId(),k.method(),k.route(),k.key(),hash,
            Timestamp.from(now.plus(Duration.ofHours(24))))!=1) throw conflict("IDEMPOTENCY_PENDING");
        IdentityPorts.Receipt r=Objects.requireNonNull(effect.get());
        if(r.status()<200||r.status()>=300||(r.json()!=null&&r.json().getBytes(StandardCharsets.UTF_8).length>1048576))
            throw new IllegalStateException("Invalid successful receipt");
        if(jdbc.update("update idempotency_records set response_status=?,response_body=?"+where,
            r.status(),r.json(),k.principalId(),k.method(),k.route(),k.key())!=1) throw new IllegalStateException("Receipt lost");
        return r;
    }
    private static long lockKey(IdentityPorts.Key k) {
        try {
            String data=k.principalId()+"\n"+k.method()+"\n"+k.route()+"\n"+k.key();
            return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8))).getLong();
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}

package com.atlantic.crm.auth;

import java.time.*;
import java.util.*;
import com.atlantic.crm.identity.IdentityPorts;
import static com.atlantic.crm.auth.AuthDtos.*;

/** Opaque session logic. No automatic activity renewal on polling, me, list or token rotation. */
public final class AuthSessionService {
    public static final Duration IDLE=Duration.ofMinutes(30), ABSOLUTE=Duration.ofHours(12);
    private final JdbcAuthRepository repo;
    private final AuthTransactions tx;
    private final Clock clock;
    public AuthSessionService(JdbcAuthRepository repo,AuthTransactions tx,Clock clock) {
        this.repo=Objects.requireNonNull(repo); this.tx=Objects.requireNonNull(tx); this.clock=Objects.requireNonNull(clock);
    }
    private JdbcAuthRepository.Current require(String token,Instant now) {
        var current=repo.current(AuthSecrets.tokenHash(token),now);
        if(current==null) throw AuthException.unauthorized();
        return current;
    }
    private JdbcAuthRepository.Current locked(String token) {
        byte[] hash=AuthSecrets.tokenHash(token);
        AuthSessionEntity before=repo.byHash(hash);
        if(before==null) throw AuthException.unauthorized();
        repo.lockUser(before.userId); // Same order as identity's user lock -> session update.
        return require(token,clock.instant());
    }
    private void capability(JdbcAuthRepository.Account account,String code) {
        if(!repo.capabilities(account).contains(code)) throw AuthException.forbidden();
    }
    /** For A108's server-side authentication. No touch; malformed/revoked/expired returns null. */
    public IdentityPorts.Principal principal(String token) {
        if(token==null) return null;
        try {
            var current=require(token,clock.instant());
            return new IdentityPorts.Principal(current.account().id(),current.account().authzVersion());
        } catch(AuthException e) {
            if(e.status()==401) return null; throw e;
        }
    }
    /** Only for explicit, server-validated successful user activity. Never expose as a public route. */
    public void recordActivity(String token) {
        tx.guarded("AUTH_ACTIVITY",a->tx.write(()->{
            var c=locked(token); a.actor(c.account().id()); Instant now=clock.instant();
            if(!repo.activity(c.session(),now,now.plus(IDLE))) throw AuthException.unauthorized();
            return null;
        }));
    }
    public SelfView me(String token) {
        return tx.guarded("AUTH_ME",a->tx.write(()->{
            var c=locked(token); a.actor(c.account().id()); return repo.view(c.account());
        }));
    }
    public List<SessionView> list(String token) {
        return tx.guarded("AUTH_SESSION_LIST",a->tx.write(()->{
            var c=locked(token); a.actor(c.account().id()); capability(c.account(),"session.self.read");
            return repo.list(c.account().id(),c.session().id);
        }));
    }
    public IssuedSession renew(String token) {
        return tx.guarded("AUTH_RENEW",a->tx.write(()->{
            var c=locked(token); a.actor(c.account().id()); String next=AuthSecrets.token();
            if(!repo.rotate(c.session(),AuthSecrets.tokenHash(next),clock.instant())) throw AuthException.unauthorized();
            a.success(c.session().id,"ROTATED"); return new IssuedSession(next,null,c.session().absoluteExpiresAt);
        }));
    }
    /** Idempotent for a previously issued cookie, after transport CSRF/origin check. */
    public void logout(String token) {
        tx.guarded("AUTH_LOGOUT",a->tx.write(()->{
            byte[] hash=AuthSecrets.tokenHash(token);
            AuthSessionEntity s=repo.byHash(hash);
            if(s==null) return null;
            repo.lockUser(s.userId);
            s=repo.byHash(hash);
            if(s==null||s.revokedAt!=null) return null;
            var current=repo.current(hash,clock.instant());
            if(current==null) return null;
            a.actor(current.account().id());
            if(repo.revoke(s.userId,s.id,"LOGOUT",clock.instant())) a.success(s.id,"LOGOUT");
            return null;
        }));
    }
    /** True only when caller revoked its current session. Other user's ids are indistinguishable from missing. */
    public boolean revokeOwn(String token,UUID target) {
        if(target==null) throw AuthException.bad();
        return tx.guarded("AUTH_SESSION_REVOKE",a->tx.write(()->{
            var c=locked(token); a.actor(c.account().id()); capability(c.account(),"session.self.revoke");
            if(!repo.own(c.account().id(),target)) throw AuthException.missing();
            Instant now=clock.instant();
            if(repo.revoke(c.account().id(),target,"SELF_REVOKE",now)) a.success(target,"SELF_REVOKE");
            boolean self=c.session().id.equals(target);
            if(!self&&!repo.activity(c.session(),now,now.plus(IDLE))) throw AuthException.unauthorized();
            return self;
        }));
    }
    /** Called from IdentityService in its existing transaction. No independent commit. */
    public void revokeAllInIdentityTransaction(UUID userId,String reason,Instant now) {
        if(userId==null||reason==null||now==null) throw AuthException.unavailable();
        repo.revokeAll(userId,reason,now);
    }
}

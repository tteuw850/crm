package com.atlantic.crm.auth;

import java.time.*;
import java.util.*;
import static com.atlantic.crm.auth.AuthDtos.*;

/** Real password login. KDF outside database lock, then re-check identity/hash under user lock. */
public final class AuthLoginService {
    private final JdbcAuthRepository repo;
    private final AuthTransactions tx;
    private final Argon2idPasswords passwords;
    private final AuthRateLimiter limiter;
    private final Clock clock;
    private record Verified(boolean valid,String upgrade) {}
    public AuthLoginService(JdbcAuthRepository repo,AuthTransactions tx,Argon2idPasswords passwords,AuthRateLimiter limiter,Clock clock) {
        this.repo=Objects.requireNonNull(repo); this.tx=Objects.requireNonNull(tx); this.passwords=Objects.requireNonNull(passwords);
        this.limiter=Objects.requireNonNull(limiter); this.clock=Objects.requireNonNull(clock);
    }
    public IssuedSession login(String email,String password,String peer) {
        return tx.guarded("AUTH_LOGIN",a->{
            String normalized=AuthSecrets.normalizedEmail(email); AuthSecrets.passwordInput(password);
            limiter.login(normalized,Objects.requireNonNull(peer));
            var before=repo.byEmail(normalized);
            String hash=before!=null&&before.active()?before.passwordHash():null;
            Verified check=limiter.expensive(()->{
                boolean valid=passwords.matches(password,hash);
                return new Verified(valid,valid&&passwords.needsUpgrade(hash)?passwords.encode(password):null);
            });
            if(!check.valid()||before==null) throw AuthException.unauthorized();
            return tx.write(()->{
                repo.lockUser(before.id());
                var account=repo.byId(before.id());
                if(account==null||!account.active()||account.authzVersion()!=before.authzVersion()||
                    !Objects.equals(account.passwordHash(),hash)) throw AuthException.unauthorized();
                a.actor(account.id());
                Instant now=clock.instant();
                if(repo.liveCount(account,now)>=10) throw AuthException.limited(60);
                if(check.upgrade()!=null) repo.rehash(account,check.upgrade());
                String token=AuthSecrets.token(); AuthSessionEntity s=new AuthSessionEntity();
                s.id=UUID.randomUUID(); s.userId=account.id(); s.tokenHash=AuthSecrets.tokenHash(token);
                s.authzVersion=account.authzVersion(); s.createdAt=now; s.lastSeenAt=now;
                s.idleExpiresAt=now.plus(AuthSessionService.IDLE); s.absoluteExpiresAt=now.plus(AuthSessionService.ABSOLUTE);
                repo.insert(s); a.success(s.id,"LOGIN");
                return new IssuedSession(token,repo.view(account),s.absoluteExpiresAt);
            });
        });
    }
}

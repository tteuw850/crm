package com.atlantic.crm.auth;

import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.auth.AuthUnitTest.*;

class AuthSessionPostgresTest extends AuthPostgresFixture {
    private Fixture active(String email,String role) {
        return fixture(account(email,"ACTIVE",role,SESSION_FIXTURE_PHC));
    }
    @Test void persistedOnlyHashAndCurrentPrincipal() {
        Fixture f=active("active@example.test","MASTER");
        byte[] stored=jdbc.queryForObject("select token_hash from sessions where id=?",byte[].class,f.id());
        assertThat(stored).containsExactly(AuthSecrets.tokenHash(f.token())).hasSize(32);
        assertThat(sessions.principal(f.token()).userId()).isEqualTo(f.user());
        assertThat(sessions.me(f.token()).email()).isEqualTo("active@example.test");
        assertThat(sessions.me(f.token()).capabilities()).contains("identity.user.manage","session.self.read");
        assertThat(sessions.principal("invalid")).isNull();
        assertThat(sessions.principal(AuthSecrets.token())).isNull();
    }
    @Test void pendingDisabledAuthzMismatchAndInactiveRoleAreDenied() {
        Fixture f=active("a@example.test","MASTER");
        jdbc.update("update users set status='DISABLED' where id=?",f.user());
        status(401,()->sessions.me(f.token()));
        jdbc.update("update users set status='PENDING_ACTIVATION' where id=?",f.user());
        assertThat(sessions.principal(f.token())).isNull();
        jdbc.update("update users set status='ACTIVE',authz_version=1 where id=?",f.user());
        assertThat(sessions.principal(f.token())).isNull();
        jdbc.update("update users set authz_version=0 where id=?",f.user());
        jdbc.update("update roles set active=false where code='MASTER'");
        status(401,()->sessions.me(f.token()));
        assertThat(count("select count(*) from audit_events where outcome='DENIED'")).isEqualTo(2);
    }
    @Test void exactIdleBoundaryAndReadDoesNotExtend() {
        Fixture f=active("idle@example.test","MASTER");
        clock.advance(Duration.ofMinutes(29)); sessions.me(f.token()); sessions.list(f.token());
        assertThat(sessions.principal(f.token())).isNotNull();
        clock.advance(Duration.ofMinutes(1));
        status(401,()->sessions.me(f.token()));
    }
    @Test void explicitActivityExtendsIdleButNeverAbsolute() {
        Fixture f=active("activity@example.test","MASTER");
        for(int i=0;i<24;i++) { clock.advance(Duration.ofMinutes(29)); sessions.recordActivity(f.token()); }
        clock.advance(Duration.ofMinutes(23));
        sessions.recordActivity(f.token());
        var view=sessions.list(f.token()).getFirst();
        assertThat(view.idleExpiresAt()).isEqualTo(view.absoluteExpiresAt());
        clock.advance(Duration.ofMinutes(1)); status(401,()->sessions.me(f.token()));
    }
    @Test void rotationDoesNotExtendIdleAndOldTokenFails() {
        Fixture f=active("renew@example.test","MASTER");
        var before=sessions.list(f.token()).getFirst();
        clock.advance(Duration.ofMinutes(25));
        var rotated=sessions.renew(f.token());
        assertThat(rotated.token()).isNotEqualTo(f.token());
        assertThat(sessions.principal(f.token())).isNull();
        assertThat(sessions.principal(rotated.token()).userId()).isEqualTo(f.user());
        var after=sessions.list(rotated.token()).getFirst();
        assertThat(after.id()).isEqualTo(before.id());
        assertThat(after.idleExpiresAt()).isEqualTo(before.idleExpiresAt());
        assertThat(after.absoluteExpiresAt()).isEqualTo(before.absoluteExpiresAt());
        assertThat(after.lastSeenAt()).isEqualTo(before.lastSeenAt());
        clock.advance(Duration.ofMinutes(5)); status(401,()->sessions.me(rotated.token()));
    }
    @Test void concurrentRotationHasExactlyOneWinner() throws Exception {
        Fixture f=active("race@example.test","MASTER");
        var ready=new CountDownLatch(2); var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            Callable<Integer> task=()->{
                ready.countDown(); if(!go.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("barrier");
                try {sessions.renew(f.token()); return 204;} catch(AuthException e) {return e.status();}
            };
            var a=pool.submit(task); var b=pool.submit(task);
            assertThat(ready.await(5,TimeUnit.SECONDS)).isTrue(); go.countDown();
            assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,401);
        }
        assertThat(count("select count(*) from sessions where id=? and token_version=1",f.id())).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where action='AUTH_RENEW' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void logoutIdempotentAndNoSessionResurrection() {
        Fixture f=active("logout@example.test","MASTER");
        sessions.logout(f.token()); sessions.logout(f.token());
        assertThat(sessions.principal(f.token())).isNull();
        status(401,()->sessions.renew(f.token()));
        assertThat(count("select count(*) from audit_events where action='AUTH_LOGOUT' and outcome='SUCCESS'")).isEqualTo(1);
    }
    @Test void ownSessionListAndRevokeRejectOtherUsersAndMissing() {
        Fixture f=active("own@example.test","SELLER_INTERNAL");
        Fixture same=fixture(f.user()); Fixture other=active("other@example.test","MASTER");
        assertThat(sessions.list(f.token())).extracting(AuthDtos.SessionView::id).containsExactlyInAnyOrder(f.id(),same.id());
        status(404,()->sessions.revokeOwn(f.token(),other.id()));
        status(404,()->sessions.revokeOwn(f.token(),UUID.randomUUID()));
        assertThat(sessions.revokeOwn(f.token(),same.id())).isFalse();
        assertThat(sessions.revokeOwn(f.token(),same.id())).isFalse();
        assertThat(sessions.principal(same.token())).isNull();
        assertThat(sessions.principal(other.token())).isNotNull();
        assertThat(sessions.revokeOwn(f.token(),f.id())).isTrue();
        assertThat(sessions.principal(f.token())).isNull();
    }
    @Test void capabilityRemovedFromOwnSessionDeniesOperation() {
        Fixture f=active("cap@example.test","SELLER_INTERNAL");
        jdbc.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='SELLER_INTERNAL')",ts());
        status(403,()->sessions.list(f.token())); status(403,()->sessions.revokeOwn(f.token(),f.id()));
        assertThat(sessions.me(f.token()).capabilities()).isEmpty();
    }
    @Test void rollbackRotationAndRevocationPreservesDenialAudit() {
        Fixture f=active("rollback@example.test","MASTER");
        failSuccess.set(true); status(503,()->sessions.renew(f.token()));
        assertThat(sessions.principal(f.token())).isNotNull();
        assertThat(count("select count(*) from sessions where id=? and token_version=0",f.id())).isEqualTo(1);
        failSuccess.set(true); status(503,()->sessions.logout(f.token()));
        assertThat(sessions.principal(f.token())).isNotNull();
        assertThat(count("select count(*) from audit_events where outcome='FAILURE'")).isEqualTo(2);
        assertThat(count("select count(*) from audit_events where outcome='SUCCESS'")).isZero();
    }
    @Test void identityPortReadsCookieAndRevocationSharesTransaction() {
        Fixture f=active("port@example.test","MASTER"); Fixture second=fixture(f.user());
        var http=new AuthHttpSecurity(URI.create("https://crm.example.test"),false,key(),clock);
        var adapter=new AuthIdentitySessions(sessions,http);
        var req=new MockHttpServletRequest(); req.setCookies(new Cookie(http.sessionCookieName(),f.token()));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
        try {
            assertThat(adapter.current().userId()).isEqualTo(f.user());
            status(503,()->adapter.revokeAll(f.user(),"USER_DISABLED",clock.instant()));
            var t=new TransactionTemplate(manager);
            t.executeWithoutResult(st->{adapter.revokeAll(f.user(),"USER_DISABLED",clock.instant()); st.setRollbackOnly();});
            assertThat(adapter.current()).isNotNull();
            t.executeWithoutResult(st->{adapter.revokeAll(f.user(),"USER_DISABLED",clock.instant());});
            assertThat(adapter.current()).isNull(); assertThat(sessions.principal(second.token())).isNull();
        } finally { RequestContextHolder.resetRequestAttributes(); }
        assertThat(adapter.current()).isNull();
    }
    @Test void expiredOrRevokedTokenCannotRecordActivity() {
        Fixture f=active("activity2@example.test","MASTER");
        sessions.logout(f.token()); status(401,()->sessions.recordActivity(f.token()));
        Fixture g=active("activity3@example.test","MASTER");
        clock.advance(Duration.ofMinutes(30)); status(401,()->sessions.recordActivity(g.token()));
    }

    @Test void concurrentRotationAndIdentityRevocationCannotResurrectSession() throws Exception {
        Fixture f=active("revoke-race@example.test","MASTER");
        var ready=new CountDownLatch(2); var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var rotation=pool.submit(()->{
                ready.countDown(); if(!go.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("barrier");
                try { return sessions.renew(f.token()).token(); }
                catch(AuthException ex) { assertThat(ex.status()).isEqualTo(401); return null; }
            });
            var revocation=pool.submit(()->{
                ready.countDown(); if(!go.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("barrier");
                new TransactionTemplate(manager).executeWithoutResult(st->{
                    repo.lockUser(f.user());
                    sessions.revokeAllInIdentityTransaction(f.user(),"USER_DISABLED",clock.instant());
                });
                return true;
            });
            assertThat(ready.await(5,TimeUnit.SECONDS)).isTrue(); go.countDown();
            String next=rotation.get(15,TimeUnit.SECONDS); assertThat(revocation.get(15,TimeUnit.SECONDS)).isTrue();
            assertThat(sessions.principal(f.token())).isNull();
            if(next!=null) assertThat(sessions.principal(next)).isNull();
        }
        assertThat(count("select count(*) from sessions where id=? and revoked_at is not null",f.id())).isEqualTo(1);
    }
}

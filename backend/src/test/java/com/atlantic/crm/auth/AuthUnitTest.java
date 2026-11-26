package com.atlantic.crm.auth;

import java.net.URI;
import java.time.*;
import java.util.*;
import java.security.SecureRandom;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthUnitTest {
    static class MutableClock extends Clock {
        private volatile Instant now=Instant.parse("2026-11-26T12:00:00Z");
        void advance(Duration d) { now=now.plus(d); }
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId z) { if(!z.equals(ZoneOffset.UTC)) throw new IllegalArgumentException(); return this; }
    }
    static byte[] key() { byte[] k=new byte[32]; new SecureRandom().nextBytes(k); return k; }
    static void status(int n,Runnable work) { assertThat(assertThrows(AuthException.class,work::run).status()).isEqualTo(n); }
    static MockHttpServletRequest req(String origin,String csrf) {
        var req=new MockHttpServletRequest();
        if(origin!=null) req.addHeader("Origin",origin);
        if(csrf!=null) req.addHeader("X-CSRF-Token",csrf);
        return req;
    }
    @Test void opaqueCanonical256BitTokensAndSha256() throws Exception {
        var a=AuthSecrets.token(); var b=AuthSecrets.token();
        assertThat(a).hasSize(43).isNotEqualTo(b);
        assertThat(Base64.getUrlDecoder().decode(a)).hasSize(32);
        assertThat(AuthSecrets.tokenHash(a)).containsExactly(java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getUrlDecoder().decode(a)));
        status(401,()->AuthSecrets.tokenHash(a+"=")); status(401,()->AuthSecrets.tokenHash("bad"));
    }
    @Test void csrfRequiresExactOriginAndCookieBinding() {
        var clock=new MutableClock(); var http=new AuthHttpSecurity(URI.create("https://crm.example.test"),false,key(),clock);
        String token=AuthSecrets.token(),csrf=http.csrf("session",token);
        http.checkCsrf(req("https://crm.example.test",csrf),"session",token);
        status(403,()->http.checkCsrf(req(null,csrf),"session",token));
        status(403,()->http.checkCsrf(req("https://other.example.test",csrf),"session",token));
        status(403,()->http.checkCsrf(req("https://crm.example.test",csrf),"session",AuthSecrets.token()));
        status(403,()->http.checkCsrf(req("https://crm.example.test",csrf),"pre",token));
        var duplicate=req("https://crm.example.test",csrf); duplicate.addHeader("Origin","https://crm.example.test");
        status(403,()->http.checkCsrf(duplicate,"session",token));
        clock.advance(Duration.ofMinutes(10));
        status(403,()->http.checkCsrf(req("https://crm.example.test",csrf),"session",token));
    }
    @Test void secureHostOnlyCookiesAndLoopbackException() {
        var clock=new MutableClock(); var http=new AuthHttpSecurity(URI.create("https://crm.example.test"),false,key(),clock);
        String cookie=http.issueSession(AuthSecrets.token(),clock.instant().plusSeconds(100)).toString();
        assertThat(cookie).startsWith("__Host-crm_session=").contains("HttpOnly","Secure","SameSite=Lax","Path=/","Max-Age=100").doesNotContain("Domain=");
        assertThat(http.clearSession().toString()).contains("Max-Age=0");
        assertThrows(IllegalArgumentException.class,()->new AuthHttpSecurity(URI.create("http://crm.example.test"),true,key(),clock));
        assertThrows(IllegalArgumentException.class,()->new AuthHttpSecurity(URI.create("http://localhost:3000"),false,key(),clock));
        var dev=new AuthHttpSecurity(URI.create("http://localhost:3000"),true,key(),clock);
        assertThat(dev.issueSession(AuthSecrets.token(),clock.instant().plusSeconds(100)).toString()).startsWith("crm_dev_session=").doesNotContain("Secure");
    }
    @Test void duplicateSessionCookiesDeniedAndNoHeaderPrincipal() {
        var http=new AuthHttpSecurity(URI.create("https://crm.example.test"),false,key(),new MutableClock());
        var req=new MockHttpServletRequest(); req.addHeader("X-User-Id",UUID.randomUUID().toString());
        assertThat(http.session(req)).isNull();
        req.setCookies(new Cookie(http.sessionCookieName(),AuthSecrets.token()),new Cookie(http.sessionCookieName(),AuthSecrets.token()));
        status(401,()->http.session(req));
    }
    @Test void limiterAccountPeerGlobalAndWindow() {
        var clock=new MutableClock();
        var limiter=new AuthRateLimiter(clock,key(),2,3,4,100,60);
        limiter.login("a@example.test","peer1"); limiter.login("a@example.test","peer1");
        status(429,()->limiter.login("a@example.test","peer2"));
        limiter.login("b@example.test","peer1");
        status(429,()->limiter.login("c@example.test","peer1"));
        limiter.login("c@example.test","peer2");
        status(429,()->limiter.login("d@example.test","peer3"));
        clock.advance(Duration.ofMinutes(1));
        limiter.login("a@example.test","peer1");
    }
    @Test void limiterCapacityAndCsrfSeparate() {
        var clock=new MutableClock(); var limiter=new AuthRateLimiter(clock,key(),10,10,10,3,60);
        limiter.login("one@example.test","peer");
        status(429,()->limiter.login("other@example.test","peer"));
        clock.advance(Duration.ofMinutes(1)); limiter.csrf("peer");
        status(429,()->limiter.login("other@example.test","peer"));
    }
    @Test void validatesPhcBoundsWithoutInvokingMissingProvider() {
        String salt=Base64.getEncoder().withoutPadding().encodeToString(new byte[16]);
        String hash=Base64.getEncoder().withoutPadding().encodeToString(new byte[32]);
        String phc="$argon2id$v=19$m=65536,t=3,p=1$"+salt+"$"+hash;
        assertThat(Argon2idPasswords.accepted(phc)).isTrue();
        assertThat(Argon2idPasswords.accepted(phc.replace("65536","999999"))).isFalse();
        assertThat(Argon2idPasswords.accepted(phc.replace("argon2id","argon2i"))).isFalse();
        assertThat(Argon2idPasswords.accepted(null)).isFalse();
    }
    @Test void inputAndDtoContainNoSecret() {
        assertThat(AuthSecrets.normalizedEmail(" TEST@Example.Test ")).isEqualTo("test@example.test");
        status(400,()->AuthSecrets.normalizedEmail("bad")); status(400,()->AuthSecrets.passwordInput("x".repeat(1025)));
        assertThat(Arrays.stream(AuthDtos.SelfView.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName)).doesNotContain("passwordHash","token","authzVersion");
        assertThat(Arrays.stream(AuthDtos.SessionView.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName)).doesNotContain("token","tokenHash");
    }
}

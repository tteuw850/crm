package com.atlantic.crm.auth;

import java.net.URI;
import java.time.*;
import java.util.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static com.atlantic.crm.auth.AuthUnitTest.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real Argon2id required; no skip or fallback if provider missing. */
class AuthLoginPostgresTest extends AuthPostgresFixture {
    private static final String PASSWORD="Synthetic-Only-Password";
    private AuthLoginService login(Argon2idPasswords passwords) {
        return new AuthLoginService(repo,tx,passwords,new AuthRateLimiter(clock,key()),clock);
    }
    @Test void argon2RealSaltVerificationAndUpgrade() {
        var passwords=new Argon2idPasswords();
        String a=passwords.encode(PASSWORD),b=passwords.encode(PASSWORD);
        assertThat(a).startsWith("$argon2id$v=19$m=65536,t=3,p=1$").isNotEqualTo(b);
        assertThat(passwords.matches(PASSWORD,a)).isTrue();
        assertThat(passwords.matches("incorrect",a)).isFalse();
        assertThat(passwords.matches(PASSWORD,null)).isFalse();
        assertThat(passwords.matches(PASSWORD,"invalid")).isFalse();
        assertThat(passwords.needsUpgrade(a)).isFalse();
        var low=new org.springframework.security.crypto.argon2.Argon2PasswordEncoder(16,32,1,19456,2);
        String previous=low.encode(PASSWORD);
        assertThat(passwords.matches(PASSWORD,previous)).isTrue();
        assertThat(passwords.needsUpgrade(previous)).isTrue();
        UUID id=account("rehash@example.test","ACTIVE","MASTER",previous);
        login(passwords).login("rehash@example.test",PASSWORD,"peer");
        String updated=jdbc.queryForObject("select password_hash from users where id=?",String.class,id);
        assertThat(updated).startsWith("$argon2id$v=19$m=65536,t=3,p=1$");
        assertThat(passwords.matches(PASSWORD,updated)).isTrue();
    }
    @Test void realLoginHashOnlyAndUniformFailures() {
        var passwords=new Argon2idPasswords(); var service=login(passwords);
        UUID u=account("valid@example.test","ACTIVE","MASTER",passwords.encode(PASSWORD));
        var issued=service.login(" Valid@Example.Test ",PASSWORD,"peer");
        assertThat(issued.user().id()).isEqualTo(u);
        assertThat(sessions.principal(issued.token()).userId()).isEqualTo(u);
        assertThat(jdbc.queryForObject("select token_hash from sessions where user_id=?",byte[].class,u)).containsExactly(AuthSecrets.tokenHash(issued.token()));
        status(401,()->service.login("valid@example.test","incorrect","peer"));
        status(401,()->service.login("unknown@example.test",PASSWORD,"peer"));
        account("disabled@example.test","DISABLED","MASTER",passwords.encode(PASSWORD));
        status(401,()->service.login("disabled@example.test",PASSWORD,"peer"));
        account("pending@example.test","PENDING_ACTIVATION","MASTER",null);
        status(401,()->service.login("pending@example.test",PASSWORD,"peer"));
        assertThat(count("select count(*) from sessions")).isEqualTo(1);
        assertThat(count("select count(*) from audit_events where outcome='DENIED' and actor_id is null")).isEqualTo(4);
    }
    @Test void loginRateLimitAndAuditRollback() {
        var passwords=new Argon2idPasswords(); var service=login(passwords);
        UUID u=account("limit@example.test","ACTIVE","MASTER",passwords.encode(PASSWORD));
        failSuccess.set(true); status(503,()->service.login("limit@example.test",PASSWORD,"peer"));
        assertThat(count("select count(*) from sessions where user_id=?",u)).isZero();
        assertThat(count("select count(*) from audit_events where outcome='FAILURE'")).isEqualTo(1);
        for(int i=0;i<4;i++) status(401,()->service.login("limit@example.test","wrong","peer"));
        status(429,()->service.login("limit@example.test",PASSWORD,"peer"));
        clock.advance(Duration.ofMinutes(15));
        assertThat(service.login("limit@example.test",PASSWORD,"peer").user().id()).isEqualTo(u);
    }
    @Test void httpCsrfLoginRenewLogoutAndNoSecretBody() throws Exception {
        var passwords=new Argon2idPasswords(); var limiter=new AuthRateLimiter(clock,key());
        account("http@example.test","ACTIVE","MASTER",passwords.encode(PASSWORD));
        var http=new AuthHttpSecurity(URI.create("https://crm.example.test"),false,key(),clock);
        var controller=new AuthController(new AuthLoginService(repo,tx,passwords,limiter,clock),sessions,http,tx,limiter);
        var mvc=MockMvcBuilders.standaloneSetup(controller).build();
        var json=JsonMapper.builder().build();
        String payload="{\"email\":\"http@example.test\",\"password\":\""+PASSWORD+"\"}";
        mvc.perform(post("/api/v1/auth/login").contentType("application/json").content(payload)).andExpect(status().isForbidden());
        var csrf=mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        String preValue=csrf.getHeader("Set-Cookie").split(";",2)[0].split("=",2)[1];
        Cookie pre=new Cookie(http.preCookieName(),preValue);
        String csrfToken=json.readTree(csrf.getContentAsString()).get("csrfToken").asText();
        var response=mvc.perform(post("/api/v1/auth/login").cookie(pre).header("Origin","https://crm.example.test")
                .header("X-CSRF-Token",csrfToken).contentType("application/json").content(payload))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("http@example.test"))
            .andExpect(jsonPath("$.token").doesNotExist()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        String raw=response.getHeaders("Set-Cookie").getFirst().split(";",2)[0].split("=",2)[1];
        Cookie session=new Cookie(http.sessionCookieName(),raw);
        mvc.perform(get("/api/v1/auth/me").cookie(session)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/renew").cookie(session).header("Origin","https://crm.example.test"))
            .andExpect(status().isForbidden());
        var bound=mvc.perform(get("/api/v1/auth/csrf").cookie(session)).andReturn().getResponse();
        String boundToken=json.readTree(bound.getContentAsString()).get("csrfToken").asText();
        var renew=mvc.perform(post("/api/v1/auth/renew").cookie(session).header("Origin","https://crm.example.test").header("X-CSRF-Token",boundToken))
            .andExpect(status().isNoContent()).andReturn().getResponse();
        String next=renew.getHeader("Set-Cookie").split(";",2)[0].split("=",2)[1];
        Cookie rotated=new Cookie(http.sessionCookieName(),next);
        mvc.perform(get("/api/v1/auth/me").cookie(session)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/logout").cookie(rotated).header("Origin","https://crm.example.test").header("X-CSRF-Token",boundToken))
            .andExpect(status().isForbidden());
        var fresh=mvc.perform(get("/api/v1/auth/csrf").cookie(rotated)).andReturn().getResponse();
        String freshToken=json.readTree(fresh.getContentAsString()).get("csrfToken").asText();
        mvc.perform(post("/api/v1/auth/logout").cookie(rotated).header("Origin","https://crm.example.test").header("X-CSRF-Token",freshToken))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").cookie(rotated)).andExpect(status().isUnauthorized());
    }

    @Test void concurrentValidLoginsProduceDistinctIndependentSessions() throws Exception {
        var passwords=new Argon2idPasswords(); var service=login(passwords);
        UUID u=account("concurrent@example.test","ACTIVE","MASTER",passwords.encode(PASSWORD));
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var ready=new java.util.concurrent.CountDownLatch(2); var go=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<AuthDtos.IssuedSession> job=()->{
                ready.countDown(); if(!go.await(5,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("barrier");
                return service.login("concurrent@example.test",PASSWORD,"peer");
            };
            var a=pool.submit(job); var b=pool.submit(job);
            assertThat(ready.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue(); go.countDown();
            var first=a.get(30,java.util.concurrent.TimeUnit.SECONDS); var second=b.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(first.token()).isNotEqualTo(second.token());
            assertThat(sessions.principal(first.token()).userId()).isEqualTo(u);
            assertThat(sessions.principal(second.token()).userId()).isEqualTo(u);
            sessions.logout(first.token());
            assertThat(sessions.principal(second.token()).userId()).isEqualTo(u);
        }
        assertThat(count("select count(*) from sessions where user_id=?",u)).isEqualTo(2);
    }
    @Test void liveSessionCapDoesNotRevokeExistingSessions() {
        var passwords=new Argon2idPasswords(); var service=login(passwords);
        UUID u=account("cap@example.test","ACTIVE","MASTER",passwords.encode(PASSWORD));
        Fixture first=fixture(u); for(int i=1;i<10;i++) fixture(u);
        status(429,()->service.login("cap@example.test",PASSWORD,"peer"));
        assertThat(count("select count(*) from sessions where user_id=? and revoked_at is null",u)).isEqualTo(10);
        assertThat(sessions.principal(first.token())).isNotNull();
    }
}

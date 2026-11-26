package com.atlantic.crm.auth;

import java.net.URI;
import java.time.Duration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static com.atlantic.crm.auth.AuthUnitTest.*;

class SessionMutationFacadeTest {
    private static final String ORIGIN = "https://crm.example.test";
    private final MutableClock clock = new MutableClock();
    private final AuthHttpSecurity http = new AuthHttpSecurity(URI.create(ORIGIN), false, key(), clock);
    private MockHttpServletRequest request(String origin, String csrf, String token) {
        var request = req(origin, csrf);
        if (token != null) request.setCookies(new Cookie(http.sessionCookieName(), token));
        return request;
    }
    @Test void acceptsValidSessionBindingAndOrigin() {
        String token = AuthSecrets.token();
        http.validateSessionMutation(request(ORIGIN, http.csrf("session", token), token));
        http.validateOrigin(req(ORIGIN, null));
    }
    @Test void rejectsMissingWrongExpiredAndPreSessionBinding() {
        String token = AuthSecrets.token(), csrf = http.csrf("session", token);
        status(403, () -> http.validateSessionMutation(request(ORIGIN, csrf, null)));
        status(403, () -> http.validateSessionMutation(request(ORIGIN, null, token)));
        status(403, () -> http.validateSessionMutation(request(ORIGIN, csrf, AuthSecrets.token())));
        status(403, () -> http.validateSessionMutation(request(ORIGIN, http.csrf("pre", token), token)));
        status(403, () -> http.validateSessionMutation(request(ORIGIN, csrf, "invalid")));
        clock.advance(Duration.ofMinutes(10));
        status(403, () -> http.validateSessionMutation(request(ORIGIN, csrf, token)));
    }
    @Test void rejectsInvalidOriginsAndDuplicateHeadersOrCookies() {
        String token = AuthSecrets.token(), csrf = http.csrf("session", token);
        status(403, () -> http.validateOrigin(req(null, null)));
        status(403, () -> http.validateSessionMutation(request("https://other.example.test", csrf, token)));
        var duplicate = request(ORIGIN, csrf, token);
        duplicate.addHeader("Origin", ORIGIN);
        status(403, () -> http.validateSessionMutation(duplicate));
        var duplicateCsrf = request(ORIGIN, csrf, token);
        duplicateCsrf.addHeader("X-CSRF-Token", csrf);
        status(403, () -> http.validateSessionMutation(duplicateCsrf));
        var cookies = request(ORIGIN, csrf, token);
        cookies.setCookies(new Cookie(http.sessionCookieName(), token), new Cookie(http.sessionCookieName(), token));
        status(401, () -> http.validateSessionMutation(cookies));
    }
}

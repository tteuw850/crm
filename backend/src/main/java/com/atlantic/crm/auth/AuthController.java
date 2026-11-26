package com.atlantic.crm.auth;

import java.util.*;
import java.util.function.Supplier;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.auth.AuthDtos.*;

@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(name="crm.auth.enabled",havingValue="true")
public final class AuthController {
    private final AuthLoginService login;
    private final AuthSessionService sessions;
    private final AuthHttpSecurity http;
    private final AuthTransactions audit;
    private final AuthRateLimiter limiter;
    public AuthController(AuthLoginService login,AuthSessionService sessions,AuthHttpSecurity http,AuthTransactions audit,AuthRateLimiter limiter) {
        this.login=Objects.requireNonNull(login); this.sessions=Objects.requireNonNull(sessions);
        this.http=Objects.requireNonNull(http); this.audit=Objects.requireNonNull(audit); this.limiter=Objects.requireNonNull(limiter);
    }
    private <T> T transport(String action,Supplier<T> validation) {
        try { return validation.get(); }
        catch(AuthException e) { audit.transportFailure(action,e); throw e; }
    }
    private static ResponseEntity.BodyBuilder noStore(int status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).header("Pragma","no-cache");
    }
    private static UUID uuid(String s) {
        try { UUID id=UUID.fromString(s); if(!id.toString().equalsIgnoreCase(s)) throw AuthException.bad(); return id; }
        catch(IllegalArgumentException|NullPointerException e) { throw AuthException.bad(); }
    }
    private record LoginInput(String email,String password) {
        @Override public String toString() { return "LoginInput[redacted]"; }
    }
    /** Candidate bootstrap endpoint for A108/BFF. No session secret in the body. */
    @GetMapping("/csrf")
    public ResponseEntity<CsrfView> csrf(HttpServletRequest req) {
        return transport("AUTH_CSRF",()->{
            if(req.getHeader("Origin")!=null) http.checkOrigin(req);
            limiter.csrf(http.peer(req));
            String token=http.session(req);
            if(sessions.principal(token)!=null) return noStore(200).body(new CsrfView(http.csrf("session",token)));
            String pre=http.pre(req);
            try { AuthSecrets.tokenHash(pre); } catch(AuthException e) { pre=AuthSecrets.token(); }
            return noStore(200).header(HttpHeaders.SET_COOKIE,http.issuePre(pre).toString()).body(new CsrfView(http.csrf("pre",pre)));
        });
    }
    @PostMapping("/login")
    public ResponseEntity<SelfView> login(@RequestBody Map<String,Object> body,HttpServletRequest req) {
        LoginInput input=transport("AUTH_LOGIN",()->{
            http.checkCsrf(req,"pre",http.pre(req));
            if(body==null||!body.keySet().equals(Set.of("email","password"))
                ||!(body.get("email") instanceof String email)||!(body.get("password") instanceof String password))
                throw AuthException.bad();
            return new LoginInput(email,password);
        });
        IssuedSession result=login.login(input.email(),input.password(),http.peer(req));
        return noStore(200).header(HttpHeaders.SET_COOKIE,http.issueSession(result.token(),result.absoluteExpiresAt()).toString())
            .header(HttpHeaders.SET_COOKIE,http.clearPre().toString()).body(result.user());
    }
    @GetMapping("/me")
    public ResponseEntity<SelfView> me(HttpServletRequest req) {
        String token=transport("AUTH_ME",()->http.session(req));
        return noStore(200).body(sessions.me(token));
    }
    @PostMapping("/renew")
    public ResponseEntity<Void> renew(HttpServletRequest req) {
        String token=mutationToken(req,"AUTH_RENEW");
        IssuedSession result=sessions.renew(token);
        return noStore(204).header(HttpHeaders.SET_COOKIE,http.issueSession(result.token(),result.absoluteExpiresAt()).toString()).build();
    }
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest req) {
        String token=mutationToken(req,"AUTH_LOGOUT");
        sessions.logout(token);
        return noStore(204).header(HttpHeaders.SET_COOKIE,http.clearSession().toString()).build();
    }
    @GetMapping("/sessions")
    public ResponseEntity<List<SessionView>> sessions(HttpServletRequest req) {
        String token=transport("AUTH_SESSION_LIST",()->http.session(req));
        return noStore(200).body(sessions.list(token));
    }
    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> revoke(@PathVariable String id,HttpServletRequest req) {
        String token=mutationToken(req,"AUTH_SESSION_REVOKE");
        UUID target=transport("AUTH_SESSION_REVOKE",()->uuid(id));
        boolean current=sessions.revokeOwn(token,target);
        var response=noStore(204);
        if(current) response.header(HttpHeaders.SET_COOKIE,http.clearSession().toString());
        return response.build();
    }
    private String mutationToken(HttpServletRequest req,String action) {
        return transport(action,()->{
            String token=http.session(req);
            if(token==null) throw AuthException.unauthorized();
            http.checkCsrf(req,"session",token);
            return token;
        });
    }
    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ProblemDetail> error(AuthException ex) {
        var problem=ProblemDetail.forStatus(HttpStatusCode.valueOf(ex.status()));
        problem.setTitle(ex.code()); problem.setDetail("Operacao de autenticacao nao concluida.");
        var response=noStore(ex.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if(ex.retryAfter()>0) response.header("Retry-After",Long.toString(ex.retryAfter()));
        return response.body(problem);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored) {
        try { audit.transportFailure("AUTH_INVALID_REQUEST",AuthException.bad()); return error(AuthException.bad()); }
        catch(AuthException e) { return error(e); }
    }
}

package com.atlantic.crm.auth;

import java.net.URI;
import java.time.*;
import java.security.MessageDigest;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Cookie;
import org.springframework.http.ResponseCookie;

/** Explicit trusted browser origin; never infer origin or peer from forwarded headers. */
public final class AuthHttpSecurity {
    private final URI origin;
    private final boolean secure;
    private final byte[] csrfKey;
    private final Clock clock;
    public AuthHttpSecurity(URI origin,boolean devLoopback,byte[] csrfKey,Clock clock) {
        this.origin=Objects.requireNonNull(origin); this.clock=Objects.requireNonNull(clock);
        if(origin.getHost()==null||origin.getRawUserInfo()!=null||origin.getRawQuery()!=null||origin.getRawFragment()!=null
            ||(origin.getRawPath()!=null&&!origin.getRawPath().isEmpty())||csrfKey==null||csrfKey.length<32)
            throw new IllegalArgumentException("Explicit origin and CSRF key required");
        secure="https".equals(origin.getScheme());
        if(!secure&&!(devLoopback&&"http".equals(origin.getScheme())&&
            Set.of("localhost","127.0.0.1","[::1]").contains(origin.getHost())))
            throw new IllegalArgumentException("HTTPS required outside explicit loopback development");
        this.csrfKey=csrfKey.clone();
    }
    public String sessionCookieName() { return secure?"__Host-crm_session":"crm_dev_session"; }
    public String preCookieName() { return secure?"__Host-crm_pre":"crm_dev_pre"; }
    String cookie(HttpServletRequest req,String name) {
        Cookie[] cookies=req.getCookies(); if(cookies==null) return null;
        String value=null; boolean found=false;
        for(Cookie c:cookies) if(name.equals(c.getName())) {
            if(found) throw AuthException.unauthorized(); found=true; value=c.getValue();
        }
        return value;
    }
    String session(HttpServletRequest req) { return cookie(req,sessionCookieName()); }
    String pre(HttpServletRequest req) { return cookie(req,preCookieName()); }
    String peer(HttpServletRequest req) {
        String peer=req.getRemoteAddr(); return peer==null?"unknown":peer;
    }
    /** Transport validation only: caller must independently authenticate and authorize the request. */
    public void validateSessionMutation(HttpServletRequest req) {
        checkCsrf(req,"session",session(req));
    }
    /** Validates the configured browser origin without exposing credentials. */
    public void validateOrigin(HttpServletRequest req) {
        checkOrigin(req);
    }
    void checkOrigin(HttpServletRequest req) {
        List<String> values=Collections.list(req.getHeaders("Origin"));
        if(values.size()!=1||!origin.toASCIIString().equals(values.getFirst())) throw AuthException.forbidden();
    }
    String csrf(String purpose,String binding) {
        byte[] digest=AuthSecrets.tokenHash(binding);
        long expiry=clock.instant().plus(Duration.ofMinutes(10)).getEpochSecond();
        String nonce=AuthSecrets.token();
        String payload=expiry+"."+nonce;
        return payload+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(
            AuthSecrets.mac(csrfKey,purpose+"|"+AuthSecrets.fingerprint(digest)+"|"+payload));
    }
    void checkCsrf(HttpServletRequest req,String purpose,String binding) {
        checkOrigin(req);
        List<String> values=Collections.list(req.getHeaders("X-CSRF-Token"));
        if(values.size()!=1||binding==null) throw AuthException.forbidden();
        String value=values.getFirst();
        try {
            if(value.length()>128) throw AuthException.forbidden();
            String[] parts=value.split("\\.",-1); if(parts.length!=3) throw AuthException.forbidden();
            long expiry=Long.parseLong(parts[0]),now=clock.instant().getEpochSecond();
            if(expiry<=now||expiry>now+600||!parts[0].equals(Long.toString(expiry))) throw AuthException.forbidden();
            AuthSecrets.tokenHash(parts[1]);
            byte[] expected=AuthSecrets.mac(csrfKey,purpose+"|"+AuthSecrets.fingerprint(AuthSecrets.tokenHash(binding))+"|"+parts[0]+"."+parts[1]);
            if(!MessageDigest.isEqual(expected,Base64.getUrlDecoder().decode(parts[2]))) throw AuthException.forbidden();
        } catch(IllegalArgumentException|AuthException ex) { throw AuthException.forbidden(); }
    }
    ResponseCookie issueSession(String token,Instant absolute) {
        long seconds=Math.max(0,Duration.between(clock.instant(),absolute).getSeconds());
        return cookieValue(sessionCookieName(),token,seconds);
    }
    ResponseCookie issuePre(String token) { return cookieValue(preCookieName(),token,600); }
    ResponseCookie clearSession() { return cookieValue(sessionCookieName(),"",0); }
    ResponseCookie clearPre() { return cookieValue(preCookieName(),"",0); }
    private ResponseCookie cookieValue(String name,String value,long maxAge) {
        return ResponseCookie.from(name,value).httpOnly(true).secure(secure).sameSite("Lax")
            .path("/").maxAge(maxAge).build();
    }
}

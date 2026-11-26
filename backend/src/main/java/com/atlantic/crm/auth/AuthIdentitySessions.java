package com.atlantic.crm.auth;

import java.time.Instant;
import java.util.*;
import org.springframework.web.context.request.*;
import com.atlantic.crm.identity.IdentityPorts;

/** Real servlet-cookie adapter for the A103 port; no header or DTO principal injection. */
public final class AuthIdentitySessions implements IdentityPorts.Sessions {
    private final AuthSessionService sessions;
    private final AuthHttpSecurity http;
    public AuthIdentitySessions(AuthSessionService sessions,AuthHttpSecurity http) {
        this.sessions=Objects.requireNonNull(sessions); this.http=Objects.requireNonNull(http);
    }
    @Override public IdentityPorts.Principal current() {
        if(!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) return null;
        try { return sessions.principal(http.session(attrs.getRequest())); }
        catch(AuthException e) { if(e.status()==401) return null; throw e; }
    }
    @Override public void revokeAll(UUID userId,String reason,Instant now) {
        sessions.revokeAllInIdentityTransaction(userId,reason,now);
    }
}

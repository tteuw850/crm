package com.atlantic.crm.security.filter;

import com.atlantic.crm.auth.AuthException;
import com.atlantic.crm.identity.IdentityPorts;
import java.io.IOException;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.*;
import org.springframework.web.filter.OncePerRequestFilter;

/** Real database session on each request. Business services must reauthorize resource and capability. */
public final class ApiSessionFilter extends OncePerRequestFilter {
    private final IdentityPorts.Sessions sessions;
    private final SessionMutationVerifier mutations;
    private final ApiDenials denials;
    public ApiSessionFilter(IdentityPorts.Sessions sessions,SessionMutationVerifier mutations,ApiDenials denials) {
        this.sessions=Objects.requireNonNull(sessions); this.mutations=Objects.requireNonNull(mutations);
        this.denials=Objects.requireNonNull(denials);
    }
    private static boolean mutation(String method) { return !Set.of("GET","HEAD","OPTIONS").contains(method); }
    private static String path(HttpServletRequest r) { return r.getRequestURI().substring(r.getContextPath().length()); }
    private static boolean authControllerMutation(String path,String method) {
        return ("POST".equals(method)&&Set.of("/api/v1/auth/login","/api/v1/auth/renew","/api/v1/auth/logout").contains(path))
            ||("DELETE".equals(method)&&path.matches("/api/v1/auth/sessions/[0-9a-fA-F-]{36}"));
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        response.setHeader("Cache-Control","no-store");
        RequestAttributes previous=RequestContextHolder.getRequestAttributes();
        var attrs=new ServletRequestAttributes(request,response);
        RequestContextHolder.setRequestAttributes(attrs);
        IdentityPorts.Principal principal=null;
        try {
            try {
                principal=sessions.current();
                if(principal!=null) {
                    var ctx=SecurityContextHolder.createEmptyContext();
                    ctx.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,List.of()));
                    SecurityContextHolder.setContext(ctx);
                }
                if(mutation(request.getMethod())&&!authControllerMutation(path(request),request.getMethod())) {
                    if(principal==null) { denials.reject(response,401,null,"API_SESSION_REQUIRED"); return; }
                    mutations.validate(request);
                }
            } catch(AuthException ex) { denials.reject(response,ex.status(),principal,"API_SECURITY_REJECTED"); return; }
            catch(RuntimeException ex) { denials.reject(response,503,principal,"API_SECURITY_UNAVAILABLE"); return; }
            chain.doFilter(request,response);
        } finally {
            SecurityContextHolder.clearContext();
            attrs.requestCompleted();
            if(previous==null) RequestContextHolder.resetRequestAttributes();
            else RequestContextHolder.setRequestAttributes(previous);
        }
    }
}

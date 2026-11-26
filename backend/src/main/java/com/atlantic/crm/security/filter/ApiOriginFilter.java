package com.atlantic.crm.security.filter;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;

/** Restrictive transport allowlist for browser Origin, not a replacement for session CSRF. */
public final class ApiOriginFilter extends OncePerRequestFilter {
    private final String origin;
    private final ApiDenials denials;
    public ApiOriginFilter(String origin,ApiDenials denials) { this.origin=origin; this.denials=denials; }
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,IOException {
        List<String> origins=Collections.list(req.getHeaders("Origin"));
        if(!origins.isEmpty()&&(origins.size()!=1||!origin.equals(origins.getFirst()))) {
            denials.reject(res,403,null,"API_ORIGIN_REJECTED"); return;
        }
        chain.doFilter(req,res);
    }
}

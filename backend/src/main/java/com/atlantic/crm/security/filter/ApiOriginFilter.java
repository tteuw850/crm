package com.atlantic.crm.security.filter;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;

/** Validate transport CORS against the same allowlist used by CorsFilter.
 * Session-bound origin/CSRF remains the A104 verifier's responsibility. */
public final class ApiOriginFilter extends OncePerRequestFilter {
    private final CorsConfigurationSource source;
    private final ApiDenials denials;
    public ApiOriginFilter(CorsConfigurationSource source,ApiDenials denials) {
        this.source=Objects.requireNonNull(source); this.denials=Objects.requireNonNull(denials);
    }
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,IOException {
        List<String> origins=Collections.list(req.getHeaders("Origin"));
        if(!origins.isEmpty()) {
            CorsConfiguration cors=source.getCorsConfiguration(req);
            if(origins.size()!=1||cors==null||cors.getAllowedOrigins()==null||!cors.getAllowedOrigins().contains(origins.getFirst())) {
                denials.reject(res,403,null,"API_ORIGIN_REJECTED"); return;
            }
            boolean preflight=CorsUtils.isPreFlightRequest(req);
            List<String> methods=Collections.list(req.getHeaders("Access-Control-Request-Method"));
            try {
                if(preflight&&methods.size()!=1) throw new IllegalArgumentException();
                HttpMethod method=HttpMethod.valueOf(preflight?methods.getFirst():req.getMethod());
                if(cors.checkHttpMethod(method)==null) throw new IllegalArgumentException();
                if(preflight) {
                    List<String> requested=new ArrayList<>();
                    for(String header:Collections.list(req.getHeaders("Access-Control-Request-Headers")))
                        for(String name:header.split(",",-1)) {
                            if(name.isBlank()) throw new IllegalArgumentException();
                            requested.add(name.strip());
                        }
                    List<String> accepted=cors.checkHeaders(requested);
                    if(accepted==null||accepted.size()!=requested.size()) throw new IllegalArgumentException();
                }
            } catch(IllegalArgumentException ex) {
                denials.reject(res,403,null,"API_CORS_REJECTED"); return;
            }
        }
        chain.doFilter(req,res);
    }
}

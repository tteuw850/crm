package com.atlantic.crm.security.filter;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import com.atlantic.crm.identity.IdentityPorts;
import org.springframework.security.core.context.SecurityContextHolder;

/** Buffer only bounded JSON request bodies; no logging or persistence of their content. */
public final class ApiBodyLimitFilter extends OncePerRequestFilter {
    static final int MAX=65536;
    private final ApiDenials denials;
    public ApiBodyLimitFilter(ApiDenials denials) { this.denials=denials; }
    private static IdentityPorts.Principal principal() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null&&a.getPrincipal() instanceof IdentityPorts.Principal p?p:null;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws IOException,ServletException {
        if(Set.of("GET","HEAD","OPTIONS").contains(request.getMethod())) { chain.doFilter(request,response); return; }
        if(request.getContentLengthLong()>MAX) { denials.reject(response,413,principal(),"API_BODY_LIMIT"); return; }
        String enc=request.getHeader("Content-Encoding");
        if(enc!=null&&!"identity".equalsIgnoreCase(enc)) { denials.reject(response,415,principal(),"API_BODY_ENCODING"); return; }
        byte[] bytes=request.getInputStream().readNBytes(MAX+1);
        if(bytes.length>MAX) { denials.reject(response,413,principal(),"API_BODY_LIMIT"); return; }
        if(bytes.length==0) { chain.doFilter(request,response); return; }
        String media=request.getContentType();
        if(media==null||!media.split(";",2)[0].strip().equalsIgnoreCase("application/json")) {
            denials.reject(response,415,principal(),"API_BODY_MEDIA"); return;
        }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public int getContentLength() { return bytes.length; }
            @Override public long getContentLengthLong() { return bytes.length; }
            @Override public ServletInputStream getInputStream() {
                var in=new ByteArrayInputStream(bytes);
                return new ServletInputStream() {
                    @Override public int read() { return in.read(); }
                    @Override public int read(byte[] b,int off,int len) { return in.read(b,off,len); }
                    @Override public boolean isFinished() { return in.available()==0; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous API only"); }
                };
            }
            @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8)); }
        },response);
    }
}

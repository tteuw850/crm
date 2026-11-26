package com.atlantic.crm.auth;

public final class AuthException extends RuntimeException {
    private final int status;
    private final String code;
    private final long retryAfter;
    private AuthException(int status,String code,long retryAfter) { super(code); this.status=status; this.code=code; this.retryAfter=retryAfter; }
    public int status() { return status; }
    public String code() { return code; }
    public long retryAfter() { return retryAfter; }
    static AuthException bad() { return new AuthException(400,"INVALID_INPUT",0); }
    static AuthException unauthorized() { return new AuthException(401,"INVALID_CREDENTIALS_OR_SESSION",0); }
    static AuthException forbidden() { return new AuthException(403,"FORBIDDEN",0); }
    static AuthException missing() { return new AuthException(404,"NOT_FOUND",0); }
    static AuthException limited(long seconds) { return new AuthException(429,"RATE_LIMITED",Math.max(1,seconds)); }
    static AuthException unavailable() { return new AuthException(503,"AUTH_DEPENDENCY_UNAVAILABLE",0); }
}

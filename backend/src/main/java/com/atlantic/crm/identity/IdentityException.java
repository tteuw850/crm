package com.atlantic.crm.identity;

public final class IdentityException extends RuntimeException {
    private final int status;
    private final String code;
    public IdentityException(int status, String code) { super(code); this.status=status; this.code=code; }
    public int status() { return status; }
    public String code() { return code; }
    static IdentityException bad() { return new IdentityException(400,"INVALID_INPUT"); }
    static IdentityException unauthenticated() { return new IdentityException(401,"SESSION_REQUIRED"); }
    static IdentityException forbidden() { return new IdentityException(403,"FORBIDDEN"); }
    static IdentityException missing() { return new IdentityException(404,"NOT_FOUND"); }
    static IdentityException conflict(String code) { return new IdentityException(409,code); }
    static IdentityException unavailable() { return new IdentityException(503,"IDENTITY_DEPENDENCY_UNAVAILABLE"); }
}

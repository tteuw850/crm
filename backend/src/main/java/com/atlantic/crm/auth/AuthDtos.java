package com.atlantic.crm.auth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {}
    public record SelfView(UUID id,String name,String email,String status,String roleCode,
                           List<UUID> teamIds,List<String> capabilities) {}
    public record SessionView(UUID id,Instant createdAt,Instant lastSeenAt,Instant idleExpiresAt,
                              Instant absoluteExpiresAt,boolean current,Instant revokedAt) {}
    public record CsrfView(String csrfToken) {}
    // Internal transport only. Not a public response DTO; never log the token.
    public static final class IssuedSession {
        private final String token;
        private final SelfView user;
        private final Instant absoluteExpiresAt;
        IssuedSession(String token,SelfView user,Instant absoluteExpiresAt) {
            this.token=token; this.user=user; this.absoluteExpiresAt=absoluteExpiresAt;
        }
        public String token() { return token; }
        public SelfView user() { return user; }
        public Instant absoluteExpiresAt() { return absoluteExpiresAt; }
        @Override public String toString() { return "IssuedSession[redacted]"; }
    }
}

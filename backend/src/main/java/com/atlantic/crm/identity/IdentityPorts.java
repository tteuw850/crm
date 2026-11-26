package com.atlantic.crm.identity;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/** Required adapters. No production fallback or anonymous principal. */
public final class IdentityPorts {
    private IdentityPorts() {}
    public record Principal(UUID userId, long authzVersion) {}
    public interface Sessions {
        /** Validate the real current session (expiry, revocation, server-derived principal). */
        Principal current();
        /** Same database transaction as the identity change, no external I/O. */
        void revokeAll(UUID userId, String reason, Instant now);
    }
    public record Key(UUID principalId, String method, String route, String key) {}
    public record Receipt(int status, String json) {}
    public interface Idempotency {
        /** Called after current authorization. Atomic reservation, hash comparison, receipt and effect
         * in caller's transaction. Replay returns original receipt; conflict/in-progress -> 409.
         * No independent commit; retention 24h candidate. Never record auth secrets. */
        Receipt execute(Key key, String canonicalHash, Instant now, Supplier<Receipt> effect);
    }
    public record Event(UUID actorId, String action, String targetType, UUID targetId,
                        String outcome, String reasonCode, UUID correlationId, Instant at,
                        java.util.Map<String,String> protectedMetadata) {
        public Event { protectedMetadata=java.util.Map.copyOf(protectedMetadata); }
    }
    public interface Audit {
        /** Same transaction as mutation and receipt; coordinate outbox in future adapter.
         * Protected metadata is restricted audit data, never returned in public DTOs or logged. */
        void success(Event event);
        /** Invoked in independent transaction after rollback. Must not reveal hidden target. */
        void deniedOrFailed(Event event);
    }
}

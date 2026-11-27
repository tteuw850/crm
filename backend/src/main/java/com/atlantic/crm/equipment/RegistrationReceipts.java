package com.atlantic.crm.equipment;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
/** Internal registration only; no HTTP route implied. Reserve principal/key, compare
 * hash, execute and persist the minimal UUID in the caller transaction. Conflict
 * or pending rejects with 409. No independent commits or production fallback. */
@FunctionalInterface
public interface RegistrationReceipts {
    UUID execute(UUID principal,String key,String hash,Instant now,Supplier<UUID> effect);
}
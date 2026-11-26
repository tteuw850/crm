package com.atlantic.crm.auth;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;

/** Maps the A102 sessions table only; identity entities remain owned by A103. */
@Entity
@Table(name="sessions")
public class AuthSessionEntity {
    protected AuthSessionEntity() {}
    @Id UUID id;
    @Column(name="user_id",nullable=false) UUID userId;
    @Column(name="token_hash",nullable=false,unique=true,columnDefinition="bytea") byte[] tokenHash;
    @Column(name="authz_version",nullable=false) long authzVersion;
    @Column(name="created_at",nullable=false) Instant createdAt;
    @Column(name="last_seen_at",nullable=false) Instant lastSeenAt;
    @Column(name="idle_expires_at",nullable=false) Instant idleExpiresAt;
    @Column(name="absolute_expires_at",nullable=false) Instant absoluteExpiresAt;
    @Column(name="revoked_at") Instant revokedAt;
    @Column(name="revoke_reason") String revokeReason;
    @Column(name="token_version",nullable=false) long tokenVersion;
}

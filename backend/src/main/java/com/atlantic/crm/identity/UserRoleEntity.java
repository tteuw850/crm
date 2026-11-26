package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="user_roles")
public class UserRoleEntity {
    protected UserRoleEntity() {}
    @Id
    UUID id;
    @Column(name="user_id",nullable=false)
    UUID userId;
    @Column(name="role_id",nullable=false)
    UUID roleId;
    @Column(name="granted_at",nullable=false)
    Instant grantedAt;
    @Column(name="revoked_at")
    Instant revokedAt;
    @Column(name="granted_by")
    UUID grantedBy;
    @Column(name="revoked_by")
    UUID revokedBy;
}

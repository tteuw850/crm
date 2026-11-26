package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="role_permissions")
public class RolePermissionEntity {
    protected RolePermissionEntity() {}
    @Id
    UUID id;
    @Column(name="role_id",nullable=false)
    UUID roleId;
    @Column(name="permission_id",nullable=false)
    UUID permissionId;
    @Column(name="granted_at",nullable=false)
    Instant grantedAt;
    @Column(name="revoked_at")
    Instant revokedAt;
}

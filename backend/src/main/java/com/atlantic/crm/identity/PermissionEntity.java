package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="permissions")
public class PermissionEntity {
    protected PermissionEntity() {}
    @Id
    UUID id;
    @Column(nullable=false,unique=true)
    String code;
    @Column(nullable=false)
    String description;
}

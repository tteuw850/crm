package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="roles")
public class RoleEntity {
    protected RoleEntity() {}
    @Id
    UUID id;
    @Column(nullable=false,unique=true)
    String code;
    @Column(nullable=false)
    String name;
    @Column(nullable=false)
    boolean active;
    @Column(nullable=false)
    long version;
    @Column(name="created_at",nullable=false)
    Instant createdAt;
    @Column(name="updated_at",nullable=false)
    Instant updatedAt;
}

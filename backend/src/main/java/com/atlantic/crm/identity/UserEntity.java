package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="users")
public class UserEntity {
    protected UserEntity() {}
    @Id
    UUID id;
    @Column(nullable=false,length=120)
    String name;
    @Column(nullable=false,length=254)
    String email;
    @Column(name="email_normalized",nullable=false,length=254,unique=true)
    String emailNormalized;
    @Column(name="password_hash")
    String passwordHash;
    @Enumerated(EnumType.STRING) @Column(nullable=false)
    UserStatus status;
    @Column(name="authz_version",nullable=false)
    long authzVersion;
    @Column(nullable=false)
    long version;
    @Column(name="created_at",nullable=false)
    Instant createdAt;
    @Column(name="updated_at",nullable=false)
    Instant updatedAt;
    @Column(name="disabled_at")
    Instant disabledAt;
}

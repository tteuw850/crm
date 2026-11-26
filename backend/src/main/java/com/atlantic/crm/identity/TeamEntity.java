package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="teams")
public class TeamEntity {
    protected TeamEntity() {}
    @Id
    UUID id;
    @Column(nullable=false,length=120)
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

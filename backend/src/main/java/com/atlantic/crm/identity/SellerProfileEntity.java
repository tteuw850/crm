package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="seller_profiles")
public class SellerProfileEntity {
    protected SellerProfileEntity() {}
    @Id
    UUID id;
    @Column(name="user_id",nullable=false,unique=true)
    UUID userId;
    @Enumerated(EnumType.STRING) @Column(nullable=false)
    SellerType type;
    @Column(nullable=false)
    boolean active;
    @Enumerated(EnumType.STRING) @Column(name="routing_status",nullable=false)
    RoutingStatus routingStatus;
    @Column(name="professional_phone")
    String professionalPhone;
    @Column(nullable=false)
    long version;
    @Column(name="created_at",nullable=false)
    Instant createdAt;
    @Column(name="updated_at",nullable=false)
    Instant updatedAt;
}

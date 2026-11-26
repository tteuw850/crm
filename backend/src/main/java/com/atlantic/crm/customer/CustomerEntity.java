package com.atlantic.crm.customer;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** Candidate mapping; JDBC repository enforces scoped reads and explicit version CAS. */
@Entity
@Table(name="customers")
public class CustomerEntity {
    protected CustomerEntity() {}
    @Id UUID id;
    @Enumerated(EnumType.STRING) @Column(nullable=false) CustomerDtos.Kind kind;
    @Column(nullable=false,length=120) String name;
    @Column(length=254) String email;
    @Column(length=16) String phone;
    @Column(length=14) String document;
    @Column(length=100) String city;
    @Column(length=2) String uf;
    @Column(nullable=false) boolean active;
    @Column(name="owner_user_id",nullable=false) UUID ownerUserId;
    @Column(name="team_id",nullable=false) UUID teamId;
    @Column(nullable=false) long version;
    @Column(name="created_at",nullable=false) Instant createdAt;
    @Column(name="updated_at",nullable=false) Instant updatedAt;
}

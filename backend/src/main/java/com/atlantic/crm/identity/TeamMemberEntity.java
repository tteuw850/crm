package com.atlantic.crm.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.identity.IdentityDtos.*;

@Entity
@Table(name="team_members")
public class TeamMemberEntity {
    protected TeamMemberEntity() {}
    @Id
    UUID id;
    @Column(name="team_id",nullable=false)
    UUID teamId;
    @Column(name="user_id",nullable=false)
    UUID userId;
    @Column(name="joined_at",nullable=false)
    Instant joinedAt;
    @Column(name="left_at")
    Instant leftAt;
    @Column(name="joined_by")
    UUID joinedBy;
}

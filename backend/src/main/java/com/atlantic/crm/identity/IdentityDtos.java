package com.atlantic.crm.identity;

import java.time.Instant;
import java.util.*;

public final class IdentityDtos {
    private IdentityDtos() {}
    public enum UserStatus { PENDING_ACTIVATION, ACTIVE, DISABLED }
    public enum RoleCode { MASTER, SUPERVISOR, SELLER_INTERNAL, SELLER_EXTERNAL }
    public enum SellerType { INTERNAL, EXTERNAL }
    public enum RoutingStatus { PARTICIPATING, PAUSED, NOT_APPLICABLE }

    public record UserView(UUID id,String name,String email,UserStatus status,String roleCode,
                           List<UUID> teamIds,long version,Instant createdAt,Instant updatedAt) {}
    public record RoleView(String code,String name,List<String> permissionCodes) {}
    public record TeamView(UUID id,String name,boolean active,long version) {}
    public record SellerView(UUID id,UUID userId,SellerType type,boolean active,RoutingStatus routingStatus,long version) {}
    public record Page<T>(List<T> items,String nextCursor) {}

    public record CreateUser(String name,String email,RoleCode roleCode,List<UUID> teamIds) {
        public CreateUser { name=IdentityInput.name(name); email=IdentityInput.email(email); teamIds=IdentityInput.ids(teamIds); }
    }
    public record PatchUser(long expectedVersion,String name,UserStatus status) {
        public PatchUser { IdentityInput.version(expectedVersion); if(name!=null) name=IdentityInput.name(name);
            if(name==null&&status==null) throw IdentityException.bad(); }
    }
    public record AssignRole(long expectedVersion,RoleCode roleCode) {
        public AssignRole { IdentityInput.version(expectedVersion); if(roleCode==null) throw IdentityException.bad(); }
    }
    public record CreateTeam(String name) { public CreateTeam { name=IdentityInput.name(name); } }
    public record PatchTeam(long expectedVersion,String name,Boolean active) {
        public PatchTeam { IdentityInput.version(expectedVersion); if(name!=null) name=IdentityInput.name(name);
            if(name==null&&active==null) throw IdentityException.bad(); }
    }
    public record SetMembers(long expectedVersion,List<UUID> userIds) {
        public SetMembers { IdentityInput.version(expectedVersion); userIds=IdentityInput.ids(userIds); }
    }
    public record CreateSeller(UUID userId,SellerType type) {
        public CreateSeller { if(userId==null||type==null) throw IdentityException.bad(); }
    }
    public record PatchSeller(long expectedVersion,SellerType type,Boolean active,RoutingStatus routingStatus) {
        public PatchSeller { IdentityInput.version(expectedVersion);
            if(type==null&&active==null&&routingStatus==null) throw IdentityException.bad(); }
    }
    public record RevokeSessions(String reason) {
        public RevokeSessions { if(reason==null||reason.isBlank()||reason.length()>500) throw IdentityException.bad(); reason=reason.strip(); }
    }
    public record UserFilter(UserStatus status,UUID teamId,String q,int limit,String cursor) {
        public UserFilter { IdentityInput.limit(limit); if(q!=null) {q=q.strip().toLowerCase(Locale.ROOT); if(q.length()>100) throw IdentityException.bad();} }
    }
}

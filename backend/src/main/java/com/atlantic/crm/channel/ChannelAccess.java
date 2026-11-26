package com.atlantic.crm.channel;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import java.util.*;
/** Trusted policy port, no default grants. Acquire identity invariant lock, resolve current
 * role, capabilities, memberships and explicit personal grants in the service transaction. */
public interface ChannelAccess {
    record Scope(Set<String> capabilities, Set<UUID> teamIds, Set<UUID> personalReadOwners,
                 Set<UUID> personalManageOwners) {
        public Scope {
            capabilities = Set.copyOf(capabilities);
            teamIds = Set.copyOf(teamIds);
            personalReadOwners = Set.copyOf(personalReadOwners);
            personalManageOwners = Set.copyOf(personalManageOwners);
        }
        public boolean has(String capability) { return capabilities.contains(capability); }
    }
    Scope lockAndResolve(Principal principal);
    boolean eligibleOwner(UUID userId, List<UUID> teamIds);
}

package com.atlantic.crm.routing;

import com.atlantic.crm.conversation.ConversationModel.ChannelRef;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import com.atlantic.crm.conversation.ConversationModel.State;
import com.atlantic.crm.identity.IdentityDtos.RoutingStatus;
import com.atlantic.crm.identity.IdentityDtos.SellerType;
import com.atlantic.crm.identity.IdentityDtos.UserStatus;
import java.util.*;

/**
 * A215 pure decision engine. Inputs must be resolved by a trusted, authorized
 * transaction adapter, not from browser DTOs. It does not mutate assignments,
 * consume attempts, infer capabilities or activate production routing.
 */
public final class RoutingSelector {
    public enum Outcome { SELECTED, NO_COVERAGE, NOT_ROUTABLE, POLICY_PENDING }
    public enum Reason { MANUAL, PORTFOLIO, ROUND_ROBIN }
    public record Seller(UUID userId, UserStatus userStatus, SellerType type,
                         boolean profileActive, RoutingStatus routingStatus,
                         Set<UUID> activeTeamIds, boolean channelAuthorized) {
        public Seller {
            Objects.requireNonNull(userId);
            Objects.requireNonNull(userStatus);
            Objects.requireNonNull(type);
            Objects.requireNonNull(routingStatus);
            activeTeamIds = Set.copyOf(activeTeamIds);
        }
    }
    /**
     * Ordered roster and cursor are supplied by a future approved adapter.
     * A null lastRotatedSeller means the start of an explicitly ordered roster.
     * The portfolio owner must be resolved from a verified customer link.
     */
    public record Snapshot(Conversation conversation, ChannelRef channel,
                           boolean teamActive, boolean operationApproved,
                           UUID portfolioOwner, List<Seller> orderedRoster,
                           UUID lastRotatedSeller) {
        public Snapshot {
            Objects.requireNonNull(conversation);
            Objects.requireNonNull(channel); channel=new ChannelRef(channel.id(),channel.kind(),channel.mode(),channel.owner(),channel.teams()==null?null:Collections.unmodifiableList(new ArrayList<>(channel.teams())));
            orderedRoster = List.copyOf(orderedRoster);
        }
    }
    public record Decision(Outcome outcome, UUID sellerId, Reason reason,
                           UUID nextCursor) {
        static Decision stop(Outcome o) { return new Decision(o, null, null, null); }
    }

    public Decision automatic(Snapshot snapshot) {
        var blocked = preflight(snapshot);
        if (blocked != null) return blocked;
        var roster = snapshot.orderedRoster();
        for (var s : roster) {
            if (s.userId().equals(snapshot.portfolioOwner()) && eligible(snapshot, s))
                return new Decision(Outcome.SELECTED, s.userId(), Reason.PORTFOLIO,
                                    snapshot.lastRotatedSeller());
        }
        if (roster.isEmpty()) return Decision.stop(Outcome.NO_COVERAGE);
        int start = 0;
        if (snapshot.lastRotatedSeller() != null) {
            for (int i=0; i<roster.size(); i++) {
                if (roster.get(i).userId().equals(snapshot.lastRotatedSeller())) {
                    start = (i+1) % roster.size();
                    break;
                }
            }
        }
        for (int offset=0; offset<roster.size(); offset++) {
            var seller = roster.get((start+offset) % roster.size());
            if (eligible(snapshot, seller))
                return new Decision(Outcome.SELECTED, seller.userId(), Reason.ROUND_ROBIN,
                                    seller.userId());
        }
        return Decision.stop(Outcome.NO_COVERAGE);
    }

    /** Manual selection is not a claim or transfer. Paused/external policy pending. */
    public Decision manual(Snapshot snapshot, UUID target) {
        Objects.requireNonNull(target);
        var blocked = preflight(snapshot);
        if (blocked != null) return blocked;
        for (var seller : snapshot.orderedRoster()) {
            if (seller.userId().equals(target) && eligible(snapshot, seller))
                return new Decision(Outcome.SELECTED, target, Reason.MANUAL,
                                    snapshot.lastRotatedSeller());
        }
        return Decision.stop(Outcome.NO_COVERAGE);
    }

    private Decision preflight(Snapshot s) {
        Objects.requireNonNull(s);
        var c=s.conversation(); var ch=s.channel();
        if (!s.operationApproved() || !s.teamActive() || c.teamId()==null || c.id()==null || c.channelId()==null || ch.id()==null || ch.kind()==null || c.version()<0 ||
            !Objects.equals(c.channelId(),ch.id()) || !"FAKE".equals(ch.mode()) ||
            ch.teams()==null || !ch.teams().contains(c.teamId()) ||
            !Set.of("WHATSAPP_OFFICIAL","WHATSAPP_PERSONAL","INSTAGRAM").contains(ch.kind()) ||
            ("WHATSAPP_PERSONAL".equals(ch.kind()) != (ch.owner()!=null)))
            return Decision.stop(Outcome.POLICY_PENDING);
        if (c.state()!=State.WAITING || c.assigneeId()!=null ||
            c.firstHumanResponseAt()!=null || c.episodeId()==null || c.closedAt()!=null)
            return Decision.stop(Outcome.NOT_ROUTABLE);
        var ids=new HashSet<UUID>();
        for(var seller:s.orderedRoster())
            if(!ids.add(seller.userId())) return Decision.stop(Outcome.POLICY_PENDING);
        // A missing cursor may represent roster changes; never silently reset it.
        if(s.lastRotatedSeller()!=null && !ids.contains(s.lastRotatedSeller()))
            return Decision.stop(Outcome.POLICY_PENDING);
        return null;
    }

    private boolean eligible(Snapshot snapshot, Seller seller) {
        return seller.userStatus()==UserStatus.ACTIVE &&
               seller.type()==SellerType.INTERNAL &&
               seller.profileActive() && seller.routingStatus()==RoutingStatus.PARTICIPATING &&
               seller.activeTeamIds().equals(Set.of(snapshot.conversation().teamId())) &&
               seller.channelAuthorized() &&
               (snapshot.channel().owner()==null ||
                snapshot.channel().owner().equals(seller.userId()));
    }
}


package com.atlantic.crm.routing;

import com.atlantic.crm.conversation.ConversationModel.Conversation;
import java.time.Instant;
import java.util.*;

public final class RoutingLifecycle {
    private RoutingLifecycle(){}
    public record Key(UUID conversationId,UUID episodeId,UUID teamId){
        public Key {Objects.requireNonNull(conversationId);Objects.requireNonNull(episodeId);Objects.requireNonNull(teamId);}
    }
    public enum Operation { AUTOMATIC, MANUAL, WORKER, HUMAN_RESPONSE, CALENDAR_CHANGE }
    public enum CycleState { WAITING, OFFERED, ANSWERED, ESCALATED, CANCELLED }
    public enum AttemptState { OFFERED, EXPIRED, ANSWERED, CANCELLED }
    public enum Transition { OFFER, RELEASE, ESCALATE }
    public enum Outcome { ASSIGNED, EXPIRED, ANSWERED, ESCALATED, CANCELLED,
        NO_COVERAGE, OUTSIDE_HOURS, NOT_DUE, ALREADY_TERMINAL, BLOCKED, RECALCULATED }
    public record Locked(RoutingSelector.Snapshot snapshot, boolean channelEnabled,
                         BusinessCalendar calendar) {
        public Locked {Objects.requireNonNull(snapshot);Objects.requireNonNull(calendar);}
    }
    public record Cycle(Key key,CycleState state,int expired,Instant firstResponse,Instant nextCheck){}
    public record Attempt(UUID id,Key key,int number,UUID sellerId,Instant assignedAt,
                          Instant deadline,AttemptState state,Instant finishedAt){}
    public record Result(Outcome outcome,UUID sellerId,UUID attemptId){}
    public record Due(Key key,Instant at,CycleState state,int expired){}
    public record Alert(Key key,Instant createdAt){}
    public record AlertAccess(boolean approved,boolean master,Set<UUID> supervisorTeams){
        public AlertAccess {supervisorTeams=Set.copyOf(supervisorTeams);}
    }

    /**
     * Trusted composition only. All calls occur inside the same JDBC transaction.
     * Lock order: identity authorization, conversation, then routing cursor/cycle.
     * Lock and revalidate real session/job, channel, team, portfolio and current
     * eligibility; hold locks until commit. No browser-provided snapshots.
     * The first human response must be a verified HUMAN acceptance for this episode,
     * never a queued message, AI, internal note or client supplied timestamp.
     */
    public interface DomainPort {
        Optional<Locked> lock(Key key,Operation operation);
        /** CAS on the exact locked conversation/version; update domain event and audit atomically. */
        void transition(Conversation expected,Operation operation,Transition change,UUID seller,Instant now);
        /** Persist the verified response in the conversation/episode if not already recorded. */
        void recordFirstResponse(Conversation expected,Operation operation,Instant first,Instant now);
        /** Explicit job authorization, no default grant. */
        boolean workerApproved();
        /** Current session and explicit permission; teams only for authorized supervisors. */
        AlertAccess alertAccess();
    }
}


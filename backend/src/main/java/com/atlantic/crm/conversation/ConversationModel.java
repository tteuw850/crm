package com.atlantic.crm.conversation;
import java.time.Instant;
import java.util.*;
public final class ConversationModel {
    private ConversationModel() {}
    public enum State { WAITING, IN_PROGRESS, ESCALATED, CLOSED }
    public enum Action { CLAIM, TRANSFER, CLOSE, REOPEN }
    public record Conversation(UUID id,UUID channelId,UUID channelIdentityId,UUID contactId,UUID leadId,
        UUID teamId,UUID assigneeId,State state,long version,UUID episodeId,Instant createdAt,
        Instant updatedAt,Instant lastActivityAt,Instant waitingSince,Instant firstHumanResponseAt,Instant closedAt) {}
    public record Episode(UUID id,UUID conversationId,Instant openedAt,Instant closedAt,
        Instant firstInboundAt,Instant firstHumanResponseAt,Instant waitingSince) {}
    public record View(Conversation conversation,Set<Action> allowedActions) {}
    public record Page(List<View> items,String nextCursor) {}
    public record Create(UUID channelId,UUID channelIdentityId,UUID contactId) {}
    public record Change(long expectedVersion,UUID targetTeamId,UUID targetAssigneeId,String reason) {}
    public record Filter(State state,UUID channelId,UUID teamId,UUID assigneeId,Boolean waiting,String q,int limit,String cursor) {}
    public record ChannelRef(UUID id,String kind,String mode,UUID owner,List<UUID> teams) {}
    public record IdentityRef(UUID id,UUID channelId,UUID contactId) {}
}

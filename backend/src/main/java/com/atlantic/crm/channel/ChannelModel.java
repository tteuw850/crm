package com.atlantic.crm.channel;
import java.time.Instant;
import java.util.*;
public final class ChannelModel {
    private ChannelModel() {}
    public enum Kind { WHATSAPP_OFFICIAL, WHATSAPP_PERSONAL, INSTAGRAM }
    public enum Mode { FAKE, SANDBOX, DISABLED }
    public enum State { ENABLED, DISABLED, UNAVAILABLE }
    public record Channel(UUID id, Kind kind, String label, Mode mode, State state,
                          List<UUID> teamIds, UUID ownerUserId, long version,
                          Instant createdAt, Instant updatedAt) {
        public Channel { teamIds = List.copyOf(teamIds); }
        public boolean sendAvailable() { return mode == Mode.FAKE && state == State.ENABLED; }
    }
    public record ChannelIdentity(UUID id, UUID channelId, String externalIdentityRef,
                                  UUID contactId, String normalizedPhone, String displayName) {}
    public record Create(Kind kind, String label, List<UUID> teamIds, UUID ownerUserId) {}
    public record Patch(long expectedVersion, String label, List<UUID> teamIds, State state) {}
    public record Page(List<Channel> items, String nextCursor) {
        public Page { items = List.copyOf(items); }
    }
}

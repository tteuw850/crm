package com.atlantic.crm.channel;

import java.time.Instant;
import java.util.*;
import static com.atlantic.crm.channel.ChannelModel.*;

/** Internal port only: no HTTP ingress, no provider credentials, no business authorization. */
public interface CommunicationAdapter {
    enum MessageType { TEXT, IMAGE, AUDIO, VIDEO, DOCUMENT, TEMPLATE, UNSUPPORTED }
    enum ReceiptStatus { SENT, DELIVERED, READ, FAILED_RETRYABLE, FAILED_FINAL }
    record Capabilities(Set<Kind> kinds,boolean deliveryLookup,boolean mediaFetch) {
        public Capabilities { kinds=Set.copyOf(kinds); }
    }
    sealed interface NormalizedEvent permits Inbound,Delivery {
        UUID channelId();
        String providerMessageId();
        String sourceEventId();
        Instant occurredAt();
    }
    record Inbound(UUID channelId,String providerMessageId,String sourceEventId,Instant occurredAt,
                   String externalIdentityRef,MessageType type,String contentRef,String text) implements NormalizedEvent {}
    record Delivery(UUID channelId,String providerMessageId,String sourceEventId,Instant occurredAt,
                    ReceiptStatus providerStatus) implements NormalizedEvent {}
    /** Constructed only by a trusted ingress after verification, never deserialized from public HTTP. */
    record VerifiedEnvelope(UUID channelId,int schemaVersion,List<NormalizedEvent> events) {
        public VerifiedEnvelope { events=List.copyOf(events); }
    }
    record SendCommand(UUID outboundMessageId,UUID channelId,UUID identityId,MessageType type,
                       String contentRef,String idempotencyToken,UUID correlationId) {}
    record ProviderRef(UUID channelId,String providerMessageId,String idempotencyToken) {}
    sealed interface SendResult permits Accepted,Rejected,Unknown {}
    record Accepted(String providerMessageId,Instant acceptedAt) implements SendResult {}
    record Rejected(String code,boolean retryable) implements SendResult {}
    record Unknown(String code) implements SendResult {}
    sealed interface DeliveryLookup permits Found,NotFound,Unsupported {}
    record Found(Accepted acceptance) implements DeliveryLookup {}
    record NotFound() implements DeliveryLookup {}
    record Unsupported() implements DeliveryLookup {}
    enum MediaResult { UNSUPPORTED, INVALID_MEDIA }
    Capabilities capabilities();
    List<NormalizedEvent> normalizeInbound(VerifiedEnvelope envelope);
    SendResult send(SendCommand command);
    DeliveryLookup queryDelivery(ProviderRef reference);
    MediaResult fetchMedia(ProviderRef reference);
}

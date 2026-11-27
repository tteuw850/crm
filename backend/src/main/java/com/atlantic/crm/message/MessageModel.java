package com.atlantic.crm.message;
import java.time.Instant;
import java.util.*;
import com.atlantic.crm.channel.CommunicationAdapter.MessageType;
public final class MessageModel {
    private MessageModel(){}
    public enum Direction { INBOUND, OUTBOUND }
    public enum ActorType { CONTACT, HUMAN, AI, SYSTEM }
    public enum Status { RECEIVED, QUEUED, SENDING, SENT, DELIVERED, READ, FAILED_RETRYABLE, FAILED_FINAL, UNKNOWN }
    public record Message(UUID id,UUID conversationId,UUID episodeId,long sequence,Direction direction,
        ActorType actorType,UUID actorId,MessageType type,String text,List<UUID> attachments,Status status,
        Instant occurredAt,Instant receivedAt,Instant createdAt,Instant acceptedAt,Instant deliveryUpdatedAt,String failureCode) {
        public Message { attachments=List.copyOf(attachments); }
    }
    // Internal identifiers never included in public history DTO.
    public record Stored(Message message,UUID channelId,String providerMessageId,String commandHash,String contentRef){}
    public record Page(List<Message> items,String nextCursor){public Page{items=List.copyOf(items);}}
    public record Outbound(UUID id,UUID conversationId,UUID episodeId,ActorType actorType,UUID actorId,
        MessageType type,String text){}
    public record AppendResult(Message message,boolean duplicate){}
    public record DeliveryUpdate(Status status,String providerMessageId,Instant acceptedAt,Instant occurredAt,String failureCode){}
}

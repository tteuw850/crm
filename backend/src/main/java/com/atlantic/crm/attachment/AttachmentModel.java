package com.atlantic.crm.attachment;
import java.time.Instant;
import java.util.*;
public final class AttachmentModel {
    private AttachmentModel(){}
    public enum State { PENDING, READY, REJECTED }
    public record Attachment(UUID id,String mimeType,long sizeBytes,String fileName,String sha256,State state){}
    public record Stored(Attachment attachment,UUID conversationId,UUID channelId,UUID messageId,UUID creatorId,Instant createdAt){}
    public record Download(Attachment attachment,byte[] bytes){
        public Download{bytes=bytes.clone();}
        @Override public byte[] bytes(){return bytes.clone();}
    }
}

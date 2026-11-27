package com.atlantic.crm.attachment;
import java.util.*;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import static com.atlantic.crm.attachment.AttachmentModel.*;
public final class AttachmentPorts {
    private AttachmentPorts(){}
    /** Must participate in caller's database transaction. No public URL, network or fallback. */
    public interface PrivateStorage {
        void put(UUID id,byte[] bytes);
        /** Return empty if absent or if stored bytes exceed the bound; never allocate beyond it. */
        Optional<byte[]> get(UUID id,long maxBytes);
    }
    /** Trusted structural inspection of bytes, never declared MIME or filename. */
    public interface ContentInspector { Optional<String> inspect(byte[] bytes); }
    public enum Verdict { CLEAN, MALICIOUS, UNAVAILABLE }
    /** Required approved scanner, no default CLEAN result. */
    public interface Scanner { Verdict inspect(byte[] bytes,String detectedMime); }
    public record Rules(long maxBytes,Map<String,Set<String>> extensions){
        public Rules{
            // A200 candidate technical ceiling, not a default commercial entitlement.
            if(maxBytes<1||maxBytes>10L*1024*1024||extensions==null||extensions.isEmpty())throw new IllegalArgumentException("Invalid approved rules");
            Map<String,Set<String>> copy=new HashMap<>();
            extensions.forEach((k,v)->{
                if(k==null||!k.matches("[a-z0-9.+-]+/[a-z0-9.+-]+")||v==null||v.isEmpty()||v.stream().anyMatch(e->e==null||!e.matches("[a-z0-9]{1,10}")))throw new IllegalArgumentException("Invalid approved type");
                copy.put(k,Set.copyOf(v));
            }); extensions=Map.copyOf(copy);
        }
    }
    public interface Policy {
        boolean create(Principal p,Conversation c);
        boolean read(Principal p,Conversation c,Stored a);
        boolean link(Principal p,Conversation c,Stored a,UUID messageId);
        Optional<Rules> rules(Principal p,Conversation c);
    }
}

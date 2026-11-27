package com.atlantic.crm.message;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
/** Required explicit commercial grant for content; no default implementation. */
@FunctionalInterface
public interface MessagePolicy {
    boolean readContent(Principal principal,Conversation conversation);
}

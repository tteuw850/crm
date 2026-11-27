package com.atlantic.crm.message;
import com.atlantic.crm.channel.CommunicationAdapter.Inbound;
import com.atlantic.crm.conversation.ConversationModel.*;
import static com.atlantic.crm.message.MessageModel.*;
/** Trusted composition supplies verified ingress/worker/session decisions; no default grants. */
public interface MessageWritePolicy {
    boolean inbound(Conversation conversation,ChannelRef channel,Inbound input);
    boolean outbound(Conversation conversation,ChannelRef channel,Outbound command);
    boolean delivery(Conversation conversation,ChannelRef channel,Message message,DeliveryUpdate update);
}

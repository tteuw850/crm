package com.atlantic.crm.conversation;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.channel.ChannelAccess.Scope;
import java.util.*;
import static com.atlantic.crm.conversation.ConversationModel.*;
/** Explicit approved grants only; implementations must not infer commercial grants from roles. */
public interface ConversationPolicy {
    enum ReadScope { TEAM, OWN, ELIGIBLE_QUEUE, NONE }
    ReadScope readScope(Principal p,Scope channelScope);
    boolean approved(Principal p,String capability,Conversation conversation);
    boolean personalAction(Principal p,Action action,ChannelRef channel);
    boolean eligible(Principal p,UUID candidate,UUID team,ChannelRef channel);
    boolean contactVisible(Principal p,UUID contactId,UUID team);
    default boolean metadataOnly(Principal p,Conversation conversation){return false;}
    default String authorizationBinding(Principal p){return "";}
    default boolean remoteSearchApproved(){return false;}
}

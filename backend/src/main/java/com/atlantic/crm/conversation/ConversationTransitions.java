package com.atlantic.crm.conversation;
import static com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.identity.IdentityException;
import java.util.UUID;
import java.time.Instant;
final class ConversationTransitions {
    private ConversationTransitions(){}
    static boolean permits(State s,Action a) {
        return switch(a){
            case CLAIM -> s==State.WAITING||s==State.ESCALATED;
            case TRANSFER -> s==State.IN_PROGRESS;
            case CLOSE -> s!=State.CLOSED;
            case REOPEN -> s==State.CLOSED;
        };
    }
    static Conversation apply(Conversation c,Action a,UUID actor,Change in,Instant now) {
        if(!permits(c.state(),a))throw new IdentityException(409,"INVALID_TRANSITION");
        if(c.version()!=in.expectedVersion())throw new IdentityException(409,"VERSION_CONFLICT");
        State state=switch(a){case CLAIM->State.IN_PROGRESS;case TRANSFER,REOPEN->State.WAITING;case CLOSE->State.CLOSED;};
        UUID assignee=switch(a){case CLAIM->actor;case TRANSFER->in.targetAssigneeId();case CLOSE->c.assigneeId();case REOPEN->null;};
        boolean reopen=a==Action.REOPEN;
        return new Conversation(c.id(),c.channelId(),c.channelIdentityId(),c.contactId(),c.leadId(),
            a==Action.TRANSFER?in.targetTeamId():c.teamId(),assignee,state,c.version()+1,
            reopen?UUID.randomUUID():c.episodeId(),c.createdAt(),now,now,
            reopen?null:c.waitingSince(),reopen?null:c.firstHumanResponseAt(),a==Action.CLOSE?now:null);
    }
}

package com.atlantic.crm.conversation;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.atlantic.crm.conversation.ConversationModel.*;
class ConversationTransitionsTest {
    static UUID id(int n){return new UUID(0,n);}
    static final Instant NOW=Instant.parse("2026-01-15T12:00:00Z");
    Conversation base(State state){return new Conversation(id(1),id(2),id(3),null,null,id(4),id(5),state,2,id(6),
        NOW,NOW,NOW,NOW,NOW,state==State.CLOSED?NOW:null);}
    @Test void exactContractMatrix(){
        assertThat(ConversationTransitions.permits(State.WAITING,Action.CLAIM)).isTrue();
        assertThat(ConversationTransitions.permits(State.ESCALATED,Action.CLAIM)).isTrue();
        assertThat(ConversationTransitions.permits(State.IN_PROGRESS,Action.TRANSFER)).isTrue();
        assertThat(ConversationTransitions.permits(State.WAITING,Action.TRANSFER)).isFalse();
        assertThat(ConversationTransitions.permits(State.CLOSED,Action.CLAIM)).isFalse();
        for(State s:State.values()){
            assertThat(ConversationTransitions.permits(s,Action.CLOSE)).isEqualTo(s!=State.CLOSED);
            assertThat(ConversationTransitions.permits(s,Action.REOPEN)).isEqualTo(s==State.CLOSED);
        }
    }
    @Test void claimUsesActorAndPreservesMetrics(){
        var next=ConversationTransitions.apply(base(State.WAITING),Action.CLAIM,id(7),new Change(2,null,null,null),NOW.plusSeconds(1));
        assertThat(next.assigneeId()).isEqualTo(id(7));assertThat(next.state()).isEqualTo(State.IN_PROGRESS);
        assertThat(next.version()).isEqualTo(3);assertThat(next.waitingSince()).isEqualTo(NOW);
        assertThat(next.firstHumanResponseAt()).isEqualTo(NOW);assertThat(next.episodeId()).isEqualTo(id(6));
    }
    @Test void reopeningCreatesNewEpisodeWithoutInventedInbound(){
        var next=ConversationTransitions.apply(base(State.CLOSED),Action.REOPEN,id(7),new Change(2,null,null,"fixture"),NOW.plusSeconds(1));
        assertThat(next.state()).isEqualTo(State.WAITING);assertThat(next.episodeId()).isNotEqualTo(id(6));
        assertThat(next.closedAt()).isNull();assertThat(next.waitingSince()).isNull();assertThat(next.firstHumanResponseAt()).isNull();
        assertThat(next.assigneeId()).isNull();
    }
    @Test void staleVersionAndWrongStateFail(){
        assertThatThrownBy(()->ConversationTransitions.apply(base(State.WAITING),Action.CLAIM,id(7),new Change(1,null,null,null),NOW))
            .isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThatThrownBy(()->ConversationTransitions.apply(base(State.CLOSED),Action.CLOSE,id(7),new Change(2,null,null,"fixture"),NOW))
            .isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
    }
    @Test void reasonAndFieldsValidated(){
        assertThatThrownBy(()->ConversationInput.change(Action.TRANSFER,new Change(0,null,id(1),"fixture"))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThatThrownBy(()->ConversationInput.change(Action.CLAIM,new Change(0,null,id(1),null))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThatThrownBy(()->ConversationInput.change(Action.CLOSE,new Change(0,null,null," "))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
    }
}

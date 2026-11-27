package com.atlantic.crm.message;
import org.junit.jupiter.api.Test;
import static com.atlantic.crm.message.MessageModel.Status.*;
import static org.assertj.core.api.Assertions.*;

class MessageStatesTest {
    @Test void exactDeclaredStates(){
        assertThat(MessageModel.Status.values()).containsExactly(RECEIVED,QUEUED,SENDING,SENT,DELIVERED,READ,FAILED_RETRYABLE,FAILED_FINAL,UNKNOWN);
    }
    @Test void sendingAndSuccessMonotonic(){
        assertThat(MessageStates.next(QUEUED,SENDING,false)).isEqualTo(SENDING);
        assertThat(MessageStates.next(SENDING,SENT,true)).isEqualTo(SENT);
        assertThat(MessageStates.next(SENT,DELIVERED,true)).isEqualTo(DELIVERED);
        assertThat(MessageStates.next(DELIVERED,READ,true)).isEqualTo(READ);
        assertThat(MessageStates.next(READ,SENT,true)).isEqualTo(READ);
        assertThat(MessageStates.next(READ,FAILED_FINAL,false)).isEqualTo(READ);
    }
    @Test void retryAndTerminalRules(){
        assertThat(MessageStates.next(SENDING,FAILED_RETRYABLE,false)).isEqualTo(FAILED_RETRYABLE);
        assertThat(MessageStates.next(FAILED_RETRYABLE,QUEUED,false)).isEqualTo(QUEUED);
        assertThat(MessageStates.next(SENDING,FAILED_FINAL,false)).isEqualTo(FAILED_FINAL);
        assertThatThrownBy(()->MessageStates.next(FAILED_FINAL,QUEUED,false)).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
    }
    @Test void ambiguousOutcomeRequiresProofNeverBlindRetry(){
        assertThat(MessageStates.next(SENDING,UNKNOWN,false)).isEqualTo(UNKNOWN);
        assertThatThrownBy(()->MessageStates.next(UNKNOWN,QUEUED,false)).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThatThrownBy(()->MessageStates.next(UNKNOWN,SENT,false)).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThat(MessageStates.next(UNKNOWN,READ,true)).isEqualTo(READ);
    }
    @Test void inboundAndQueuedCannotBeFalselyAccepted(){
        assertThatThrownBy(()->MessageStates.next(RECEIVED,READ,true)).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThatThrownBy(()->MessageStates.next(QUEUED,SENT,true)).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        assertThatThrownBy(()->MessageStates.next(SENDING,SENT,false)).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
    }
}

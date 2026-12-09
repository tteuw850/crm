package com.atlantic.crm.message;
import com.atlantic.crm.identity.IdentityException;
import static com.atlantic.crm.message.MessageModel.*;
final class MessageStates {
    static boolean success(Status s){return s==Status.SENT||s==Status.DELIVERED||s==Status.READ;}
    private static int rank(Status s){return switch(s){case SENT->1;case DELIVERED->2;case READ->3;default->0;};}
    static Status next(Status current,Status requested,boolean acceptanceProven){
        if(current==requested)return current;
        if(current==Status.RECEIVED||requested==Status.RECEIVED)throw conflict();
        if(success(current)){
            if(success(requested)&&rank(requested)>rank(current))return requested;
            return current; // stale receipt cannot regress accepted delivery
        }
        if(current==Status.FAILED_FINAL)throw conflict();
        if(success(requested)){
            if(!acceptanceProven||!(current==Status.SENDING||current==Status.UNKNOWN))throw conflict();
            return requested;
        }
        boolean allowed=switch(current){
            case QUEUED->requested==Status.SENDING||requested==Status.FAILED_FINAL;
            case SENDING->requested==Status.UNKNOWN||requested==Status.FAILED_RETRYABLE||requested==Status.FAILED_FINAL;
            case FAILED_RETRYABLE->requested==Status.QUEUED||requested==Status.FAILED_FINAL;
            default->false;
        };
        if(!allowed)throw conflict();return requested;
    }
    private static IdentityException conflict(){return new IdentityException(409,"INVALID_MESSAGE_TRANSITION");}
}

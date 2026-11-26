package com.atlantic.crm.opportunity;
import java.util.UUID;
import static com.atlantic.crm.opportunity.OpportunityModel.*;
/** Explicit approved rules, never grants/catalog defaults. */
public interface OpportunityPolicy {
    boolean approved(String role,String capability,Scope scope);
    boolean assigneeEligible(UUID actor,UUID destination,UUID teamId);
    boolean referenceReadApproved(String role,String capability,Scope scope);
    boolean initialApproved(String role,String stage,Data data);
    boolean stageApproved(String role,String stage);
    boolean dataApproved(String role,String stage,Data data);
    boolean transitionApproved(String role,String from,String to,Data data);
    boolean outcomeApproved(String role,String from,Outcome outcome,String lossReason,Data data);
}

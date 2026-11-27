package com.atlantic.crm.proposal;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.proposal.ProposalModel.*;
/** Trusted explicit commercial approvals; no production defaults. */
public interface ProposalPolicy {
    boolean approved(String role,String capability,Scope scope);
    boolean assigneeEligible(UUID actor,UUID destination,UUID teamId);
    boolean referenceReadApproved(String role,String capability,Scope scope);
    boolean creationApproved(String role,UUID customerId,UUID opportunityId,Calculated terms,Instant now);
    boolean priceApproved(String role,Calculated terms,Instant now);
    boolean revisionApproved(String role,State from,Calculated terms,Instant now);
    boolean transitionApproved(String role,State from,State to,Calculated terms,Instant now);
    boolean acceptanceApproved(String role,Calculated terms,Instant sentAt,Instant now);
}

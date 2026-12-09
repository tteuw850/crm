package com.atlantic.crm.proposal;
import java.time.Instant;
import java.util.UUID;
import static com.atlantic.crm.proposal.ProposalModel.*;
/** Trusted explicit commercial approvals; no production defaults. */
public interface ProposalPolicy extends ProposalDocumentPolicy {
    @Override default boolean downloadApproved(String role,Scope scope,Revision revision){return false;}
    @Override default boolean simulationApproved(String role,Scope scope,State state,Revision revision,Instant now){return false;}
    default boolean approvedCommercialRules(){return false;}
    default java.time.LocalDate defaultValidity(Instant now){throw ProposalErrors.forbidden();}
    boolean approved(String role,String capability,Scope scope);
    boolean assigneeEligible(UUID actor,UUID destination,UUID teamId);
    boolean referenceReadApproved(String role,String capability,Scope scope);
    boolean creationApproved(String role,UUID customerId,UUID opportunityId,Calculated terms,Instant now);
    boolean priceApproved(String role,Calculated terms,Instant now);
    boolean revisionApproved(String role,State from,Calculated terms,Instant now);
    boolean transitionApproved(String role,State from,State to,Calculated terms,Instant now);
    boolean acceptanceApproved(String role,Calculated terms,Instant sentAt,Instant now);
}

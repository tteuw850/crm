package com.atlantic.crm.proposal;

import java.time.Instant;
import static com.atlantic.crm.proposal.ProposalModel.*;

/** Explicit laboratory policy for new document capabilities. Default-deny via ProposalPolicy. */
public interface ProposalDocumentPolicy {
    boolean downloadApproved(String role,Scope scope,Revision revision);
    boolean simulationApproved(String role,Scope scope,State state,Revision revision,Instant now);
}

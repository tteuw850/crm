package com.atlantic.crm.opportunity;

import com.atlantic.crm.security.CommercialPermissions;
import java.util.*;
import static com.atlantic.crm.opportunity.OpportunityModel.*;

/** Approved stage vocabulary. Repository verifies destination, scope and reference under lock. */
public final class ApprovedOpportunityPolicy implements OpportunityPolicy {
    public static final List<String> STAGES=List.of("QUALIFICATION","NEEDS_ASSESSMENT","PROPOSAL_SENT","NEGOTIATION");
    @Override public boolean approved(String role,String cap,Scope scope){
        return CommercialPermissions.ceiling(role,cap).map(s->s.name().equals(scope.name())).orElse(false);
    }
    @Override public boolean assigneeEligible(UUID actor,UUID dest,UUID team){return actor!=null&&dest!=null&&team!=null;}
    @Override public boolean referenceReadApproved(String role,String cap,Scope scope){return "customer.read".equals(cap)&&approved(role,cap,scope);}
    @Override public boolean initialApproved(String role,String stage,Data data){return stageApproved(role,stage);}
    @Override public boolean stageApproved(String role,String stage){return stage!=null&&STAGES.contains(stage);}
    @Override public boolean dataApproved(String role,String stage,Data data){return stageApproved(role,stage)&&data!=null;}
    @Override public boolean transitionApproved(String role,String from,String to,Data data){return stageApproved(role,from)&&stageApproved(role,to)&&!from.equals(to);}
    @Override public boolean outcomeApproved(String role,String from,Outcome outcome,String reason,Data data){
        // No approved reason-code catalog; optional omission works without inventing codes.
        return stageApproved(role,from)&&(outcome==Outcome.WON||outcome==Outcome.LOST)&&reason==null;
    }
}


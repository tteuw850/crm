package com.atlantic.crm.proposal;
import com.atlantic.crm.security.CommercialPermissions;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import static com.atlantic.crm.proposal.ProposalModel.*;

/** Owner-approved commercial policy, not a grant and not automatically registered. */
public final class ApprovedProposalPolicy implements ProposalPolicy {
    private final int validityDays;
    private final ZoneId zone;
    public ApprovedProposalPolicy(int validityDays,ZoneId zone){
        if(validityDays<1)throw new IllegalArgumentException("Positive validity days required");
        this.validityDays=validityDays;this.zone=Objects.requireNonNull(zone);
    }
    public boolean approvedCommercialRules(){return true;}
    public LocalDate defaultValidity(Instant now){return LocalDate.ofInstant(now,zone).plusDays(validityDays);}
    private boolean valid(Calculated t,Instant now){return t.validUntil()!=null&&!t.validUntil().isBefore(LocalDate.ofInstant(now,zone));}
    public boolean approved(String role,String cap,Scope scope){
        return CommercialPermissions.ceiling(role,cap).map(x->x.name().equals(scope.name())).orElse(false);
    }
    public boolean referenceReadApproved(String role,String cap,Scope scope){return Set.of("customer.read","opportunity.read").contains(cap)&&approved(role,cap,scope);}
    public boolean assigneeEligible(UUID actor,UUID destination,UUID team){return actor!=null&&destination!=null&&team!=null;}
    public boolean creationApproved(String role,UUID customer,UUID opportunity,Calculated t,Instant now){return valid(t,now)&&t.payment()!=null;}
    public boolean priceApproved(String role,Calculated t,Instant now){
        if(t==null||t.subtotal()==null||t.discount()==null||t.discount().signum()<0||t.discount().compareTo(t.subtotal())>0)return false;
        return switch(role){
            case "SELLER_INTERNAL","SELLER_EXTERNAL" -> t.discount().compareTo(t.subtotal().multiply(new BigDecimal("0.10")))<=0;
            case "SUPERVISOR" -> t.discount().compareTo(t.subtotal().multiply(new BigDecimal("0.20")))<=0;
            case "MASTER" -> t.discount().signum()==0||t.discount().compareTo(t.subtotal())<0;
            default -> false;
        };
    }
    public boolean revisionApproved(String role,State from,Calculated t,Instant now){return Set.of(State.DRAFT,State.WAITING,State.COUNTEROFFER).contains(from)&&valid(t,now)&&t.payment()!=null;}
    // Explicit owner-approved transition graph; no automatic commercial state changes.
    public boolean transitionApproved(String role,State from,State to,Calculated t,Instant now){
        return (from==State.DRAFT&&to==State.WAITING)||(from==State.WAITING&&(to==State.COUNTEROFFER||to==State.REJECTED))||(from==State.COUNTEROFFER&&to==State.REJECTED);
    }
    public boolean acceptanceApproved(String role,Calculated t,Instant sentAt,Instant now){return sentAt!=null&&!sentAt.isAfter(now)&&valid(t,now)&&t.payment()!=null;}
    public boolean downloadApproved(String role,Scope scope,Revision revision){return approved(role,"proposal.document.read",scope);}
    public boolean simulationApproved(String role,Scope scope,State state,Revision revision,Instant now){
        return !"MASTER".equals(role)&&Set.of(State.DRAFT,State.WAITING,State.COUNTEROFFER).contains(state)&&
            valid(revision.terms(),now)&&revision.terms().payment()!=null;
    }
}

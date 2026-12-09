package com.atlantic.crm.aftersales;
import com.atlantic.crm.security.CommercialPermissions;
import java.util.UUID;
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
public final class ApprovedAfterSalesPolicy implements AfterSalesPolicy {
 public boolean approved(String role,String cap,Scope scope){return CommercialPermissions.ceiling(role,cap).map(s->s.name().equals(scope.name())).orElse(false);}
 public boolean referenceReadApproved(String role,String cap,Scope scope){return ("sale.read".equals(cap)||"customer.read".equals(cap))&&approved(role,cap,scope);}
 public boolean assigneeEligible(UUID actor,UUID responsible,UUID team){return actor!=null&&responsible!=null&&team!=null;}
 public boolean creationApproved(String role,Create c){return c!=null;}
 public boolean editApproved(String role,View current,String title){return current.state()!=State.COMPLETED;}
 public boolean transitionApproved(String role,View current,State next){return next==State.IN_PROGRESS||next==State.COMPLETED;}
 public boolean transitionEffectApproved(String role,View current,State next){return current.state()==State.PENDING&&next==State.IN_PROGRESS||current.state()==State.IN_PROGRESS&&next==State.COMPLETED;}
 public boolean assignmentApproved(String role,View current,UUID next){return current.state()!=State.COMPLETED;}
 public boolean trackingApproved(String role,View current,Tracking next){return current.state()!=State.COMPLETED&&(next.trackingStatus()==null||next.trackingStatus().matches("[A-Za-z0-9_-]{1,64}"));}
}


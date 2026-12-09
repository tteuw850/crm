package com.atlantic.crm.aftersales;
import java.util.UUID;
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
/** Explicit candidate approvals only; no production implementation. */
public interface AfterSalesPolicy {
    boolean approved(String role,String capability,Scope scope);
    boolean referenceReadApproved(String role,String capability,Scope scope);
    boolean assigneeEligible(UUID actor,UUID responsible,UUID team);
    boolean creationApproved(String role,Create normalized);
    boolean editApproved(String role,View current,String title);
    boolean transitionApproved(String role,View current,State next);
    default boolean transitionEffectApproved(String role,View current,State next){return true;}
    boolean assignmentApproved(String role,View current,UUID next);
    boolean trackingApproved(String role,View current,Tracking next);
}

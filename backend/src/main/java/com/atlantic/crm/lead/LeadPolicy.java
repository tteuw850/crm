package com.atlantic.crm.lead;

import java.util.UUID;
import static com.atlantic.crm.lead.LeadModel.*;

/** Trusted approved policy; no default grants or automatic routing. */
public interface LeadPolicy {
    boolean approved(String role,String capability,Scope scope);
    boolean queueEligible(UUID actor,String role,UUID teamId);
    boolean assigneeEligible(UUID actor,UUID destination,UUID teamId);
    boolean classificationApproved(String role,String code);
    boolean transitionApproved(String role,State from,State to);
    boolean customerReadApproved(String role,Scope scope);
}

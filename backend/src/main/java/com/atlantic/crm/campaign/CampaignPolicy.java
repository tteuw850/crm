package com.atlantic.crm.campaign;
import java.util.UUID;
import static com.atlantic.crm.campaign.CampaignModel.*;
/** No production adapter or implicit commercial approval. */
public interface CampaignPolicy {
    boolean approved(String role,String capability,Scope scope);
    boolean assigneeEligible(UUID actor,UUID assignee,UUID team);
    boolean referenceReadApproved(String role,String capability,Scope scope);
    boolean creationApproved(String role,Data data);
    boolean updateApproved(String role,Data previous,Data next);
    boolean filterApproved(String role,String channel,String status);
    boolean attributionApproved(String role,View campaign,UUID lead,String origin);
    boolean conversionDefinitionApproved(String role,View campaign);
}

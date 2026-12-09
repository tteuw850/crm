package com.atlantic.crm.importcsv;
import java.util.UUID;
import static com.atlantic.crm.importcsv.ImportModel.*;
/** Candidate commercial decisions; no default approval or production adapter. */
public interface ImportPolicy {
    boolean approved(String role,String capability,Scope scope);
    boolean queueEligible(UUID actor,String role,UUID team);
    boolean formatAndDedupApproved(String role,Scope scope,UUID team);
    boolean originApproved(String role,String origin);
    default boolean requiresPortfolio(){return false;}
}

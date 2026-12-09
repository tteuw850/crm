package com.atlantic.crm.importcsv;
import com.atlantic.crm.security.CommercialPermissions;
import java.util.*;
import static com.atlantic.crm.importcsv.ImportModel.*;
public final class ApprovedImportPolicy implements ImportPolicy {
    @Override public boolean approved(String role,String cap,Scope scope){
        return CommercialPermissions.ceiling(role,cap).map(s->s.name().equals(scope.name())).orElse(false);
    }
    @Override public boolean queueEligible(UUID actor,String role,UUID team){return actor!=null&&team!=null&&Set.of("MASTER","SUPERVISOR").contains(role);}
    @Override public boolean formatAndDedupApproved(String role,Scope scope,UUID team){return team!=null&&(scope==Scope.GLOBAL||scope==Scope.TEAM);}
    @Override public boolean originApproved(String role,String origin){return origin==null;}
    @Override public boolean requiresPortfolio(){return true;}
}


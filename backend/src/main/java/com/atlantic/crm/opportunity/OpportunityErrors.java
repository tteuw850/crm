package com.atlantic.crm.opportunity;
import com.atlantic.crm.identity.IdentityException;
final class OpportunityErrors {
    private OpportunityErrors(){}
    static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
    static IdentityException unauthorized(){return new IdentityException(401,"SESSION_REQUIRED");}
    static IdentityException forbidden(){return new IdentityException(403,"FORBIDDEN");}
    static IdentityException missing(){return new IdentityException(404,"NOT_FOUND");}
    static IdentityException conflict(String code){return new IdentityException(409,code);}
    static IdentityException unavailable(){return new IdentityException(503,"OPPORTUNITY_DEPENDENCY_UNAVAILABLE");}
}

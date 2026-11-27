package com.atlantic.crm.importcsv;
import com.atlantic.crm.identity.IdentityException;
final class ImportErrors {
    private ImportErrors(){}
    static IdentityException bad(){return new IdentityException(400,"INVALID_CSV");}
    static IdentityException invalid(String code){return new IdentityException(400,code);}
    static IdentityException unauthorized(){return new IdentityException(401,"SESSION_REQUIRED");}
    static IdentityException forbidden(){return new IdentityException(403,"FORBIDDEN");}
    static IdentityException conflict(String code){return new IdentityException(409,code);}
    static IdentityException unavailable(){return new IdentityException(503,"IMPORTCSV_DEPENDENCY_UNAVAILABLE");}
}

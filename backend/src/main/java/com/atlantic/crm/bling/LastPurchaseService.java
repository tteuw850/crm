package com.atlantic.crm.bling;

import com.atlantic.crm.identity.IdentityException;
import java.util.Objects;
import java.util.UUID;

/** Opt-in internal service; no production bean. Authorization is a trusted port. */
public final class LastPurchaseService {
    @FunctionalInterface
    public interface CustomerVisibility {
        /** Must enforce a current authenticated session, customer scope and explicit purchase-read policy. */
        boolean canReadPurchase(UUID customerId);
    }
    private final CustomerVisibility visibility;
    private final PurchaseLookup adapter;
    public LastPurchaseService(CustomerVisibility visibility,PurchaseLookup adapter) {
        this.visibility=Objects.requireNonNull(visibility);
        this.adapter=Objects.requireNonNull(adapter);
    }
    public PurchaseLookup.Result get(UUID customerId) {
        if(customerId==null) throw new IdentityException(400,"INVALID_CUSTOMER");
        // Reauthorize before every read, including missing and unavailable fixtures.
        boolean visible;
        try { visible=visibility.canReadPurchase(customerId); }
        catch(IdentityException e){
            if(e.status()==401)throw new IdentityException(401,"SESSION_REQUIRED");
            if(e.status()==403||e.status()==404)throw new IdentityException(404,"NOT_FOUND");
            throw new IdentityException(503,"PURCHASE_LOOKUP_UNAVAILABLE");
        }catch(RuntimeException e){throw new IdentityException(503,"PURCHASE_LOOKUP_UNAVAILABLE");}
        if(!visible)throw new IdentityException(404,"NOT_FOUND");
        PurchaseLookup.Result result; try { result=adapter.lookup(customerId); } catch(RuntimeException e){ throw new IdentityException(503,"PURCHASE_LOOKUP_UNAVAILABLE"); }
        if(result==null || !customerId.equals(result.customerId()) ||
           result.quality()!=PurchaseLookup.Quality.FAKE)
            throw new IdentityException(503,"PURCHASE_LOOKUP_UNAVAILABLE");
        return result;
    }
}


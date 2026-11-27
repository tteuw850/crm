package com.atlantic.crm.aftersales;
import java.util.UUID;
import static com.atlantic.crm.aftersales.AfterSalesModel.Scope;
/** Authoritative sale/order verification; adapter must participate in caller transaction, lock on mutations, deny unknown or inaccessible references. No production adapter. */
public interface SaleReference {
    record Query(UUID actor,String role,Scope scope,UUID actorTeam,UUID saleId,UUID customerId,UUID ownerId,UUID teamId,String orderReference){}
    boolean confirmed(Query query,boolean lock);
}

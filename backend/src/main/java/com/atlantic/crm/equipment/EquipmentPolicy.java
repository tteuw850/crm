package com.atlantic.crm.equipment;
import com.atlantic.crm.customer.CustomerPolicy.Scope;
/** Explicit approval in addition to current persisted customer capability.
 * No default implementation and no new shared permission grants. */
@FunctionalInterface
public interface EquipmentPolicy {
    enum Operation { READ, REGISTER }
    boolean approved(String role,Scope scope,Operation operation);
}
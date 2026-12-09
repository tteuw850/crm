package com.atlantic.crm.customer;

/** Required trusted policy decision, no default production implementation.
 * Caller must additionally verify persisted capability, profile and current resource. */
@FunctionalInterface
public interface CustomerPolicy {
    enum Scope { GLOBAL, TEAM, OWN }
    boolean approved(String role,String capability,Scope scope);
    default boolean requiresPortfolio(){return false;}
}

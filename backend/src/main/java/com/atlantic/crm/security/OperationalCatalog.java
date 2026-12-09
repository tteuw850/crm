package com.atlantic.crm.security;
import java.util.*;
/** Effective role ceilings only; never seeds or grants permissions. */
public final class OperationalCatalog {
 private OperationalCatalog(){}
 public static final Set<String> ROLES=Set.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL");
 public static final Set<String> ADMIN=Set.of("identity.user.read","identity.user.manage","identity.role.read","identity.role.assign","identity.team.read","identity.team.manage","identity.seller.read","identity.seller.manage","session.other.revoke");
 public static final Set<String> SELF=Set.of("session.self.read","session.self.revoke");
 public static final Set<String> BOOTSTRAP_REQUIRED=Set.of("identity.user.read","identity.user.manage","identity.role.read","identity.role.assign","session.self.read","session.self.revoke");
 public static boolean allowed(String role,String cap){return role!=null&&cap!=null&&ROLES.contains(role)&&(SELF.contains(cap)||"MASTER".equals(role)&&ADMIN.contains(cap)||(CommercialPermissions.ceiling(role,cap).isPresent()||AttendancePermissions.ceiling(role,cap).isPresent()));}
 public static Set<String> recognized(){var r=new TreeSet<String>();r.addAll(ADMIN);r.addAll(SELF);r.addAll(CommercialPermissions.catalog());r.addAll(AttendancePermissions.CAPABILITIES);return Collections.unmodifiableSet(r);}
 public static boolean effective(String role,String cap,Set<String> persisted,int teams){return allowed(role,cap)&&persisted.contains(cap)&&(SELF.contains(cap)||ADMIN.contains(cap)||CommercialPermissions.effective(role,cap,persisted,teams)||AttendancePermissions.effective(role,cap,persisted,teams));}
}


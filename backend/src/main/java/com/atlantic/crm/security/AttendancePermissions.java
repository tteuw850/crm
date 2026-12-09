package com.atlantic.crm.security;

import java.util.*;

/** Owner-approved ceilings, not persisted grants. Personal channel authorization is separate. */
public final class AttendancePermissions {
    private AttendancePermissions(){}
    public enum Scope { GLOBAL_CORPORATE, TEAM, OWN_OR_ELIGIBLE_QUEUE, OWN, OWN_ACCEPTED, ELIGIBLE_MANUAL, SPECIFIC_CHANNEL }
    public static final Set<String> CAPABILITIES=Set.of("channel.read","channel.personal.access","conversation.read",
        "conversation.claim","message.read","attachment.read","message.send","attachment.create");
    public static Optional<Scope> ceiling(String role,String cap){
        if(role==null||cap==null||!CAPABILITIES.contains(cap)||!OperationalCatalog.ROLES.contains(role))return Optional.empty();
        boolean master=role.equals("MASTER"),supervisor=role.equals("SUPERVISOR");
        return Optional.ofNullable(switch(cap){
            case "channel.personal.access" -> Scope.SPECIFIC_CHANNEL;
            case "conversation.claim" -> master?null:Scope.ELIGIBLE_MANUAL;
            case "message.send","attachment.create" -> master?null:Scope.OWN_ACCEPTED;
            case "channel.read","conversation.read" -> master?Scope.GLOBAL_CORPORATE:supervisor?Scope.TEAM:Scope.OWN_OR_ELIGIBLE_QUEUE;
            case "message.read","attachment.read" -> master?Scope.GLOBAL_CORPORATE:supervisor?Scope.TEAM:Scope.OWN;
            default -> null;
        });
    }
    public static boolean effective(String role,String cap,Set<String> persisted,int activeTeams){
        return persisted.contains(cap)&&ceiling(role,cap).isPresent()&&("MASTER".equals(role)||activeTeams==1);
    }
    public static boolean seller(String role){return "SELLER_INTERNAL".equals(role)||"SELLER_EXTERNAL".equals(role);}
    public static boolean manualRole(String role){return seller(role)||"SUPERVISOR".equals(role);}
}

package com.atlantic.crm.security;

import java.util.*;

/** Owner-approved commercial ceiling. A ceiling is not a grant: persisted permission
 * and current session/resource scope are required separately. No wildcard or role bypass. */
public final class CommercialPermissions {
    private CommercialPermissions(){}
    public enum Scope { GLOBAL, TEAM, OWN, AUDIENCE }
    private static final Map<String,Map<String,Scope>> RULES;
    static {
        var m=new HashMap<String,Map<String,Scope>>();
        add(m,"customer.read customer.purchase.read sale.read opportunity.read opportunity.create opportunity.update opportunity.link opportunity.stage.change opportunity.outcome.change opportunity.history.read task.read task.create task.update task.complete task.cancel task.history.read task.customer.link task.assign aftersales.read aftersales.create aftersales.update aftersales.state.change aftersales.tracking.update aftersales.history.read visit.read visit.create visit.update visit.cancel",Scope.GLOBAL,Scope.TEAM,Scope.OWN,Scope.OWN);
        add(m,"opportunity.assign aftersales.assign visit.assign importcsv.preview importcsv.commit lead.create campaign.create campaign.update campaign.assign campaign.lead.link campaign.lead.read campaign.opportunity.link campaign.conversion.read reports.team.read conversation.assign alert.read",Scope.GLOBAL,Scope.TEAM,null,null);
        add(m,"campaign.read",Scope.GLOBAL,Scope.TEAM,Scope.AUDIENCE,Scope.AUDIENCE);
        add(m,"notice.read",Scope.AUDIENCE,Scope.AUDIENCE,Scope.AUDIENCE,Scope.AUDIENCE);
        add(m,"campaign.publish.global notice.publish notice.publish.global notice.publish.team notice.history.read routing.calendar.manage customer.create",Scope.GLOBAL,null,null,null);
        add(m,"equipment.create equipment.update equipment.history.read lead.read lead.classify lead.history.read lead.queue.read",Scope.GLOBAL,Scope.TEAM,Scope.OWN,Scope.OWN);
        add(m,"lead.assign lead.transfer",Scope.GLOBAL,Scope.TEAM,null,null);
        add(m,"lead.claim",null,null,Scope.OWN,Scope.OWN);
        add(m,"routing.participate",null,null,Scope.OWN,null);
        add(m,"proposal.read proposal.create proposal.revise proposal.history.read proposal.document.read proposal.accept proposal.state.change",Scope.GLOBAL,Scope.TEAM,Scope.OWN,Scope.OWN);
        // Initial designation only; immutable owner thereafter. No transfer endpoint.
        add(m,"proposal.assign",Scope.GLOBAL,Scope.TEAM,null,null);
        // Proposal scope and attendance ownership are both enforced by the service.
        add(m,"proposal.send.fake",null,Scope.TEAM,Scope.OWN,Scope.OWN);
        RULES=Map.copyOf(m);
    }
    private static void add(Map<String,Map<String,Scope>> m,String caps,Scope master,Scope supervisor,Scope internal,Scope external){
        var r=new HashMap<String,Scope>();var scopes=new Scope[]{master,supervisor,internal,external};
        var roles=new String[]{"MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"};
        for(int i=0;i<roles.length;i++)if(scopes[i]!=null)r.put(roles[i],scopes[i]);
        for(String cap:caps.split(" "))if(m.put(cap,Map.copyOf(r))!=null)throw new IllegalStateException("Duplicate permission");
    }
    public static Set<String> catalog(){return RULES.keySet();}
    public static Optional<Scope> ceiling(String role,String capability){
        if(role==null||capability==null)return Optional.empty();
        return Optional.ofNullable(RULES.getOrDefault(capability,Map.of()).get(role));
    }
    public static boolean effective(String role,String capability,Set<String> persisted,int activeTeams){
        if(!persisted.contains(capability))return false;
        return ceiling(role,capability).filter(s->switch(s){
            case GLOBAL -> true;
            case AUDIENCE -> activeTeams<=1;
            case TEAM,OWN -> activeTeams==1;
        }).isPresent();
    }
    public static boolean visible(Scope scope,UUID actor,Set<UUID> teams,UUID owner,UUID team){
        if(scope==null||actor==null||team==null)return false;
        return switch(scope){
            case GLOBAL -> true;
            case TEAM -> teams.size()==1&&teams.contains(team);
            case OWN -> teams.size()==1&&teams.contains(team)&&actor.equals(owner);
            case AUDIENCE -> false; // requires explicit recipient relation, not generic ownership
        };
    }
}


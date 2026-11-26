package com.atlantic.crm.task;

import java.util.*;
import static com.atlantic.crm.task.TaskModel.*;

/**
 * A required, trusted policy port, not a grant catalog. No implementation is
 * registered in production while task capabilities and commercial rules are pending.
 * Decisions must come from an approved policy, never from an HTTP request.
 */
public interface TaskPolicy {
    record Actor(UUID id,long authzVersion,String role,UUID teamId,Set<String> capabilities) {
        public Actor { capabilities=Set.copyOf(capabilities); }
    }
    record Grant(String capability,Scope scope) {}
    Optional<Grant> grant(Actor actor,Operation operation);

    /** Additional approved resource-level assignment and customer rules. */
    boolean mayAssign(Actor actor,UUID assignee,UUID team);
    boolean mayLinkCustomer(Actor actor,UUID customer,UUID assignee,UUID team);

    static String candidateCapability(Operation operation){
        return switch(operation){
            case READ -> "task.read";
            case CREATE -> "task.create";
            case UPDATE -> "task.update";
            case COMPLETE -> "task.complete";
            case CANCEL -> "task.cancel";
            case HISTORY -> "task.history.read";
            case ASSIGN -> "task.assign";
            case LINK_CUSTOMER -> "task.customer.link";
        };
    }
    static Scope require(TaskPolicy policy,Actor actor,Operation operation) {
        var grant=policy.grant(actor,operation).orElseThrow(TaskModel::forbidden);
        if(!candidateCapability(operation).equals(grant.capability())||grant.scope()==null||
                !actor.capabilities().contains(grant.capability()))throw forbidden();
        if(grant.scope()!=Scope.GLOBAL&&actor.teamId()==null)throw forbidden();
        return grant.scope();
    }

    static boolean visible(Actor actor,Scope scope,UUID assignee,UUID team){
        return switch(scope){
            case GLOBAL -> true;
            case TEAM -> Objects.equals(actor.teamId(),team);
            case OWN -> Objects.equals(actor.teamId(),team)&&actor.id().equals(assignee);
        };
    }
}

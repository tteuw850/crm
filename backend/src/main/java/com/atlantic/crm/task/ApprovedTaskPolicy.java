package com.atlantic.crm.task;

import com.atlantic.crm.security.CommercialPermissions;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.task.TaskModel.*;

public final class ApprovedTaskPolicy implements TaskPolicy {
    private final JdbcTemplate jdbc;
    public ApprovedTaskPolicy(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    @Override public Optional<Grant> grant(Actor a,Operation op){
        String cap=TaskPolicy.candidateCapability(op);
        if(!a.capabilities().contains(cap))return Optional.empty();
        return CommercialPermissions.ceiling(a.role(),cap).filter(s->s!=CommercialPermissions.Scope.AUDIENCE)
            .map(s->new Grant(cap,Scope.valueOf(s.name())));
    }
    @Override public boolean mayAssign(Actor a,UUID assignee,UUID team){
        // TaskService and repository independently verify active unique role and team.
        return grant(a,Operation.ASSIGN).filter(g->TaskPolicy.visible(a,g.scope(),assignee,team)).isPresent();
    }
    @Override public boolean mayLinkCustomer(Actor a,UUID customer,UUID assignee,UUID team){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||!TransactionSynchronizationManager.hasResource(jdbc.getDataSource()))throw unavailable();
        var scope=CommercialPermissions.ceiling(a.role(),"customer.read");
        if(!a.capabilities().contains("customer.read")||scope.isEmpty()||!CommercialPermissions.visible(scope.get(),a.id(),
            a.teamId()==null?Set.of():Set.of(a.teamId()),assignee,team))return false;
        return jdbc.queryForList("select id from customers where id=? and team_id=? and owner_user_id=? and active for update",UUID.class,customer,team,assignee).size()==1;
    }
}


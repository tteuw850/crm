package com.atlantic.crm.security.filter;

import com.atlantic.crm.identity.IdentityPorts;
import com.atlantic.crm.shared.ApiProblems;
import java.time.Clock;
import java.io.IOException;
import java.util.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Filter-layer denial audit independent of all business work. No URL, query, cookie or header data. */
public final class ApiDenials {
    private final IdentityPorts.Audit audit;
    private final ApiProblems problems;
    private final TransactionTemplate tx;
    private final Clock clock;
    public ApiDenials(IdentityPorts.Audit audit,ApiProblems problems,PlatformTransactionManager manager,Clock clock) {
        this.audit=audit; this.problems=problems; this.clock=clock;
        tx=new TransactionTemplate(manager); tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public void reject(HttpServletResponse response,int status,IdentityPorts.Principal actor,String action) throws IOException {
        UUID correlation=UUID.randomUUID(); int requestedStatus=status;
        try {
            tx.executeWithoutResult(st->audit.deniedOrFailed(new IdentityPorts.Event(actor==null?null:actor.userId(),
                action,"API",null,requestedStatus>=500?"FAILURE":"DENIED",ApiProblems.code(requestedStatus),correlation,clock.instant(),Map.of())));
        } catch(RuntimeException ex) {
            System.getLogger(ApiDenials.class.getName()).log(System.Logger.Level.ERROR,"API audit unavailable; correlation="+correlation);
            status=503;
        }
        problems.write(response,status);
    }
}

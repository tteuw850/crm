package com.atlantic.crm.auth;

import java.time.Clock;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.atlantic.crm.identity.IdentityPorts;

/** Shared audit port; success participates in the write, denied/failure persists after rollback. */
public final class AuthTransactions {
    private final TransactionTemplate tx, independent;
    private final IdentityPorts.Audit audit;
    private final Clock clock;
    public AuthTransactions(PlatformTransactionManager manager,IdentityPorts.Audit audit,Clock clock) {
        Objects.requireNonNull(manager); this.audit=Objects.requireNonNull(audit); this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(manager); tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent=new TransactionTemplate(manager); independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    final class Attempt {
        private final String action;
        private final UUID correlation=UUID.randomUUID();
        private UUID actor;
        private Attempt(String action) { this.action=action; }
        void actor(UUID userId) { actor=userId; }
        void success(UUID sessionId,String reason) {
            audit.success(new IdentityPorts.Event(actor,action,"SESSION",sessionId,"SUCCESS",reason,correlation,clock.instant(),Map.of()));
        }
    }
    <T> T write(Supplier<T> work) { return tx.execute(status->work.get()); }
    <T> T guarded(String action,Function<Attempt,T> work) {
        Attempt attempt=new Attempt(action);
        try { return work.apply(attempt); }
        catch(RuntimeException ex) {
            AuthException safe=ex instanceof AuthException a?a:AuthException.unavailable();
            recordFailure(attempt,safe);
            throw safe;
        }
    }
    void transportFailure(String action,AuthException error) { recordFailure(new Attempt(action),error); }
    private void recordFailure(Attempt a,AuthException failure) {
        try {
            independent.executeWithoutResult(status->audit.deniedOrFailed(new IdentityPorts.Event(a.actor,a.action,"SESSION",null,
                failure.status()<500?"DENIED":"FAILURE",failure.code(),a.correlation,clock.instant(),Map.of())));
        } catch(RuntimeException e) {
            System.getLogger(AuthTransactions.class.getName()).log(System.Logger.Level.ERROR,
                "Auth audit unavailable; correlation="+a.correlation);
            throw AuthException.unavailable();
        }
    }
}

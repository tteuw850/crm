package com.atlantic.crm.shared;

import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** The JDBC adapter must participate in the exact DataSource-bound transaction. */
final class TransactionGuard {
    private TransactionGuard() {}
    static void require(JdbcTemplate jdbc) {
        if(!TransactionSynchronizationManager.isActualTransactionActive() ||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("Shared database transaction required");
    }
}

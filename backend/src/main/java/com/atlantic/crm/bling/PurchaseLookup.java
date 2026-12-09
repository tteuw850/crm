package com.atlantic.crm.bling;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** A220 internal read port. No live provider, credential, HTTP or persistence. */
public interface PurchaseLookup {
    enum Quality { FAKE }
    enum Status { FOUND, NO_PURCHASE, UNMAPPED, UNAVAILABLE }
    record Result(UUID customerId, Status status, LocalDate lastPurchase, Quality quality) {
        public Result {
            Objects.requireNonNull(customerId);
            Objects.requireNonNull(status);
            Objects.requireNonNull(quality);
            if ((status == Status.FOUND) != (lastPurchase != null))
                throw new IllegalArgumentException("PURCHASE_RESULT_INVALID");
        }
    }
    Result lookup(UUID customerId);
}


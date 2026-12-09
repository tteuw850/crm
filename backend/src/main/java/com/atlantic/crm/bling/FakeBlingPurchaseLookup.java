package com.atlantic.crm.bling;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Deterministic in-process fixture adapter. The caller supplies only synthetic
 * records already classified as qualifying purchases; provider status semantics
 * and actual external customer mappings are deliberately not inferred.
 */
public final class FakeBlingPurchaseLookup implements PurchaseLookup {
    private static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
    public record SyntheticPurchase(String reference, LocalDate date) {
        public SyntheticPurchase {
            if(reference==null || !reference.matches("fake-[A-Za-z0-9_-]{1,80}"))
                throw new IllegalArgumentException("SYNTHETIC_REFERENCE_REQUIRED");
            Objects.requireNonNull(date);
        }
    }
    public record Fixture(UUID customerId, boolean available, boolean complete,
                          List<SyntheticPurchase> qualifyingPurchases) {
        public Fixture {
            Objects.requireNonNull(customerId);
            qualifyingPurchases=List.copyOf(qualifyingPurchases);
            if(!available && (complete || !qualifyingPurchases.isEmpty()))
                throw new IllegalArgumentException("INVALID_FIXTURE");
        }
    }
    private final Map<UUID,Fixture> fixtures;
    private final Clock clock;
    public FakeBlingPurchaseLookup(Collection<Fixture> input, Clock clock) {
        this.clock=Objects.requireNonNull(clock);
        var copy=new HashMap<UUID,Fixture>();
        var references=new HashMap<String,UUID>();
        for(var fixture:input) {
            if(copy.putIfAbsent(fixture.customerId(),fixture)!=null)
                throw new IllegalArgumentException("DUPLICATE_CUSTOMER_MAPPING");
            var dates=new HashMap<String,LocalDate>();
            for(var purchase:fixture.qualifyingPurchases()) {
                var owner=references.putIfAbsent(purchase.reference(),fixture.customerId());
                if(owner!=null && !owner.equals(fixture.customerId()))
                    throw new IllegalArgumentException("CROSS_CUSTOMER_REFERENCE");
                var previous=dates.putIfAbsent(purchase.reference(),purchase.date());
                if(previous!=null && !previous.equals(purchase.date()))
                    throw new IllegalArgumentException("CONFLICTING_PURCHASE_REFERENCE");
            }
        }
        this.fixtures=Map.copyOf(copy);
    }
    @Override public Result lookup(UUID customerId) {
        Objects.requireNonNull(customerId);
        var fixture=fixtures.get(customerId);
        if(fixture==null) return new Result(customerId,Status.UNMAPPED,null,Quality.FAKE);
        if(!fixture.available() || !fixture.complete())
            return new Result(customerId,Status.UNAVAILABLE,null,Quality.FAKE);
        var today=LocalDate.now(clock.withZone(ZONE));
        if(fixture.qualifyingPurchases().stream().anyMatch(p->p.date().isAfter(today)))
            return new Result(customerId,Status.UNAVAILABLE,null,Quality.FAKE);
        var latest=fixture.qualifyingPurchases().stream().map(SyntheticPurchase::date)
            .max(Comparator.naturalOrder());
        return new Result(customerId,latest.isPresent()?Status.FOUND:Status.NO_PURCHASE,
            latest.orElse(null),Quality.FAKE);
    }
}


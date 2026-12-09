package com.atlantic.crm.bling;

import com.atlantic.crm.identity.IdentityException;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.bling.FakeBlingPurchaseLookup.*;
import static com.atlantic.crm.bling.PurchaseLookup.*;

class FakeBlingPurchaseLookupTest {
    static final UUID A=UUID.randomUUID(), B=UUID.randomUUID();
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-01T01:00:00Z"),ZoneOffset.UTC);
    static final LocalDate D=LocalDate.of(2026,11,30), EARLIER=D.minusDays(12);
    static SyntheticPurchase p(String id,LocalDate date){return new SyntheticPurchase(id,date);}
    static Fixture f(UUID id,SyntheticPurchase... purchases){return new Fixture(id,true,true,List.of(purchases));}
    static FakeBlingPurchaseLookup adapter(Fixture... fixtures){
        return new FakeBlingPurchaseLookup(List.of(fixtures),CLOCK);
    }
    @Test void latestConfirmedPurchaseIsOrderIndependent(){
        var a=adapter(f(A,p("fake-1",D),p("fake-2",EARLIER)));
        assertEquals(new Result(A,Status.FOUND,D,Quality.FAKE),a.lookup(A));
        assertEquals(a.lookup(A),a.lookup(A));
    }
    @Test void duplicatesWithSameDateAreIdempotent(){
        var item=p("fake-1",D);
        assertEquals(D,adapter(f(A,item,item)).lookup(A).lastPurchase());
    }
    @Test void conflictingDuplicateReferenceRejected(){
        assertThrows(IllegalArgumentException.class,()->adapter(f(A,p("fake-1",D),p("fake-1",EARLIER))));
    }
    @Test void crossCustomerReferenceRejected(){
        assertThrows(IllegalArgumentException.class,()->adapter(f(A,p("fake-1",D)),f(B,p("fake-1",D))));
    }
    @Test void duplicateCustomerMappingRejected(){
        assertThrows(IllegalArgumentException.class,()->adapter(f(A),f(A)));
    }
    @Test void distinguishesUnmappedNoPurchaseAndUnavailable(){
        var a=adapter(f(A),new Fixture(B,false,false,List.of()));
        assertEquals(Status.NO_PURCHASE,a.lookup(A).status());
        assertEquals(Status.UNAVAILABLE,a.lookup(B).status());
        assertEquals(Status.UNMAPPED,a.lookup(UUID.randomUUID()).status());
        assertNull(a.lookup(A).lastPurchase());assertNull(a.lookup(B).lastPurchase());
    }
    @Test void incompleteHistoryCannotClaimLatestPurchase(){
        var a=adapter(new Fixture(A,true,false,List.of(p("fake-1",D))));
        assertEquals(Status.UNAVAILABLE,a.lookup(A).status());assertNull(a.lookup(A).lastPurchase());
    }
    @Test void futureDateInBusinessTimezoneUnavailable(){
        var a=adapter(f(A,p("fake-1",D.plusDays(1))));
        assertEquals(Status.UNAVAILABLE,a.lookup(A).status());
    }
    @Test void isolatesCustomers(){
        var a=adapter(f(A,p("fake-1",EARLIER)),f(B,p("fake-2",D)));
        assertEquals(EARLIER,a.lookup(A).lastPurchase());
        assertEquals(D,a.lookup(B).lastPurchase());
    }
    @Test void realReferenceAndImpossibleFixtureRejected(){
        assertThrows(IllegalArgumentException.class,()->p("real-123",D));
        assertThrows(IllegalArgumentException.class,()->new Fixture(A,false,true,List.of()));
        assertThrows(IllegalArgumentException.class,()->new Result(A,Status.FOUND,null,Quality.FAKE));
    }
    @Test void deniedReadDoesNotCallAdapterAndRechecksPermission(){
        var calls=new AtomicInteger();var allowed=new AtomicBoolean(true);
        var delegate=adapter(f(A,p("fake-1",D)));
        var service=new LastPurchaseService(id->allowed.get() && id.equals(A),id->{calls.incrementAndGet();return delegate.lookup(id);});
        assertEquals(D,service.get(A).lastPurchase());allowed.set(false);
        assertThrows(IdentityException.class,()->service.get(A));
        assertThrows(IdentityException.class,()->service.get(B));
        assertEquals(1,calls.get());
    }
    @Test void wrongCustomerResponseFailsClosed(){
        var service=new LastPurchaseService(id->true,id->new Result(B,Status.FOUND,D,Quality.FAKE));
        assertThrows(IdentityException.class,()->service.get(A));
    }
    @Test void adapterExceptionIsSanitized(){
        var service=new LastPurchaseService(id->true,id->{throw new IllegalStateException("synthetic internal detail");});
        var error=assertThrows(IdentityException.class,()->service.get(A));
        assertEquals(503,error.status());assertEquals("PURCHASE_LOOKUP_UNAVAILABLE",error.code());
    }
    @Test void visibilityDependencyFailureIsSanitizedAndAdapterNotCalled(){
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var service=new LastPurchaseService(id->{throw new IllegalStateException("synthetic internal detail");},
            id->{calls.incrementAndGet();return adapter(f(A)).lookup(id);});
        var e=assertThrows(IdentityException.class,()->service.get(A));
        assertEquals(503,e.status());assertEquals("PURCHASE_LOOKUP_UNAVAILABLE",e.code());assertEquals(0,calls.get());
    }
    @Test void visibilityDenialDoesNotRevealInternalReason(){
        var service=new LastPurchaseService(id->{throw new IdentityException(403,"INTERNAL_POLICY_DETAIL");},
            id->{fail("Adapter must not be called");return null;});
        var e=assertThrows(IdentityException.class,()->service.get(A));
        assertEquals(404,e.status());assertEquals("NOT_FOUND",e.code());
    }
    @Test void missingResponseAndInvalidCustomerFailClosed(){
        var service=new LastPurchaseService(id->true,id->null);
        assertThrows(IdentityException.class,()->service.get(A));
        assertThrows(IdentityException.class,()->service.get(null));
    }
}


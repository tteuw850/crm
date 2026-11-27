package com.atlantic.crm.aftersales;
import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
class AfterSalesUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    static Map<String,Object> valid(){return new HashMap<>(Map.of("saleId",UUID.randomUUID().toString(),"customerId",UUID.randomUUID().toString(),"title"," Synthetic "));}
    @Test void requiresExplicitSaleAndCustomer(){
        var m=valid();assertThat(AfterSalesInput.create(m).title()).isEqualTo("Synthetic");m.remove("saleId");bad(()->AfterSalesInput.create(m));
        var n=valid();n.put("customerId","bad");bad(()->AfterSalesInput.create(n));
    }
    @Test void rejectsMassAssignmentAndUnsafeText(){
        var m=valid();m.put("teamId",UUID.randomUUID());bad(()->AfterSalesInput.create(m));m.remove("teamId");m.put("title","x\n");bad(()->AfterSalesInput.create(m));
        bad(()->AfterSalesInput.patch(Map.of("expectedVersion",0,"title","x","saleId",UUID.randomUUID())));
    }
    @Test void requiresVersionAndDistinctStates(){
        assertThat(AfterSalesInput.change(Map.of("expectedVersion",0,"fromState","PENDING","toState","IN_PROGRESS"))).isEqualTo(new ChangeState(0,State.PENDING,State.IN_PROGRESS));
        bad(()->AfterSalesInput.change(new ChangeState(0,State.PENDING,State.PENDING)));bad(()->AfterSalesInput.change(Map.of("expectedVersion",0,"fromState","PENDING","toState","SHIPPED")));bad(()->AfterSalesInput.patch(new Patch(-1,"x")));
    }
    @Test void trackingExplicitClearAndBounds(){
        Map<String,Object> m=new HashMap<>();m.put("expectedVersion",0);m.put("carrier",null);m.put("trackingCode",null);m.put("trackingStatus",null);
        assertThat(AfterSalesInput.track(m)).isEqualTo(new Track(0,new Tracking(null,null,null)));m.remove("carrier");bad(()->AfterSalesInput.track(m));
        bad(()->AfterSalesInput.track(new Track(0,new Tracking("x".repeat(121),null,null))));
    }
    @Test void filtersAndPaginationStrict(){
        assertThat(AfterSalesInput.filter(Map.of("q"," ALPHA ","state","PENDING","limit","1")).q()).isEqualTo("alpha");
        bad(()->AfterSalesInput.filter(Map.of("limit","101")));bad(()->AfterSalesInput.filter(Map.of("ownerId",UUID.randomUUID().toString())));bad(()->AfterSalesInput.filter(Map.of("cursor","x".repeat(129))));
    }
    @Test void minimalReceiptsAndImmutablePages(){
        assertThat(Arrays.stream(Mutation.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList()).containsExactly("id","version");
        List<String> rows=new ArrayList<>(List.of("x"));var p=new Page<>(rows,null);rows.clear();assertThat(p.items()).containsExactly("x");assertThrows(UnsupportedOperationException.class,()->p.items().clear());
    }
}

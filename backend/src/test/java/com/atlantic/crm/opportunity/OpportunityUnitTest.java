package com.atlantic.crm.opportunity;
import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.math.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.opportunity.OpportunityModel.*;
class OpportunityUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    @Test void exactMoneyAndDates(){
        assertThat(OpportunityInput.money("123.45")).isEqualTo(new BigDecimal("123.45"));
        assertThat(OpportunityInput.money("0")).isEqualTo(new BigDecimal("0.00"));
        assertThat(OpportunityInput.money("9999999999999999.99")).isEqualTo(new BigDecimal("9999999999999999.99"));
        for(Object v:List.of("-1","1.001","1e3","10000000000000000",1.1,"NaN"))bad(()->OpportunityInput.money(v));
        assertThat(OpportunityInput.date("2027-01-15")).isEqualTo(LocalDate.of(2027,1,15));bad(()->OpportunityInput.date("2027-02-30"));
    }
    @Test void validatesDataAndRejectsMassAssignment(){
        var c=OpportunityInput.create(Map.of("title"," Synthetic ","stage","A","estimatedValue","10.50","nextAction","Call","nextActionDate","2027-01-01"));
        assertThat(c.data().title()).isEqualTo("Synthetic");assertThat(c.data().estimatedValue()).isEqualTo(new BigDecimal("10.50"));
        bad(()->OpportunityInput.create(Map.of("title","X","stage","A","teamId",UUID.randomUUID().toString())));
        bad(()->OpportunityInput.create(Map.of("title","X","stage","A","nextActionDate","2027-01-01")));
        bad(()->OpportunityInput.patch(Map.of("expectedVersion",0,"outcome","WON")));
        bad(()->OpportunityInput.patch(Map.of("expectedVersion",0,"assigneeId",UUID.randomUUID().toString())));
    }
    @Test void terminalOutcomeAndLossReasonAreStrict(){
        assertThat(OpportunityInput.close(new Close(0,"A",Outcome.LOST,"TEST_LOSS")).lossReason()).isEqualTo("TEST_LOSS");
        assertThat(OpportunityInput.close(new Close(0,"A",Outcome.LOST,null)).lossReason()).isNull();
        bad(()->OpportunityInput.close(new Close(0,"A",Outcome.WON,"TEST_LOSS")));
        bad(()->OpportunityInput.close(new Close(0,"A",Outcome.OPEN,null)));
        bad(()->OpportunityInput.move(new Move(0,"A","A")));
        bad(()->OpportunityInput.move(new Move(-1,"A","B")));
    }
    @Test void optionalClearIsDistinctFromOmission(){
        var m=new HashMap<String,Object>();m.put("expectedVersion",1);m.put("estimatedValue",null);
        assertThat(OpportunityInput.patch(m).changes()).containsEntry("estimatedValue",null);
        m.clear();m.put("expectedVersion",1);m.put("customerId",null);m.put("leadId",null);
        assertThat(OpportunityInput.links(m).customerId()).isNull();
        bad(()->OpportunityInput.links(Map.of("expectedVersion",1,"leadId",UUID.randomUUID().toString())));
    }
    @Test void validatesFiltersAndNoPiiInReceipts(){
        bad(()->OpportunityInput.filter(Map.of("teamId",UUID.randomUUID().toString())));
        bad(()->OpportunityInput.filter(Map.of("limit","101")));bad(()->OpportunityInput.filter(Map.of("outcome","INVALID")));
        assertThat(OpportunityInput.filter(Map.of("q"," ALPHA ","stage","A")).q()).isEqualTo("alpha");
        assertThat(Arrays.stream(Mutation.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList()).containsExactly("id","version");
    }
}

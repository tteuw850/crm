package com.atlantic.crm.proposal;
import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.math.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.proposal.ProposalModel.*;
class ProposalUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    static LineInput line(String quantity,String price){return new LineInput("Synthetic item",new BigDecimal(quantity),new BigDecimal(price));}
    static Terms terms(List<LineInput> lines,BigDecimal discount){return new Terms("Synthetic",LocalDate.parse("2027-01-01"),lines,discount);}
    @Test void exactCalculationAndCanonicalScale(){
        var result=ProposalInput.calculate(terms(List.of(line("2.500","100"),line("3","20.25")),new BigDecimal("10.75")));
        assertThat(result.subtotal()).isEqualTo(new BigDecimal("310.75"));
        assertThat(result.total()).isEqualTo(new BigDecimal("300.00"));
        assertThat(result.items().getFirst().quantity()).isEqualTo(new BigDecimal("2.500"));
        assertThat(result.items().getFirst().subtotal()).isEqualTo(new BigDecimal("250.00"));
        assertThat(ProposalInput.calculate(terms(List.of(line("1","0")),null)).total()).isEqualTo(new BigDecimal("0.00"));
    }
    @Test void rejectsRoundingOverflowAndExcessDiscount(){
        bad(()->ProposalInput.calculate(terms(List.of(line("0.001","0.01")),null)));
        bad(()->ProposalInput.calculate(terms(List.of(line("2","9999999999999999.99")),null)));
        bad(()->ProposalInput.calculate(terms(List.of(line("1","9999999999999999.99"),line("1","0.01")),null)));
        bad(()->ProposalInput.calculate(terms(List.of(line("1","10.00")),new BigDecimal("10.01"))));
        bad(()->ProposalInput.calculate(terms(List.of(line("1","10.00")),new BigDecimal("-1"))));
    }
    @Test void validatesQuantitiesValuesAndDates(){
        for(Object v:List.of("-1","1.001","1e3","10000000000000000",1.1,"NaN"))bad(()->ProposalInput.money(v));
        for(Object v:List.of("0","-1","0.0001","1000000000",0.1))bad(()->ProposalInput.quantity(v));
        assertThat(ProposalInput.quantity("0.001")).isEqualTo(new BigDecimal("0.001"));
        assertThat(ProposalInput.date("2027-01-15")).isEqualTo(LocalDate.of(2027,1,15));
        bad(()->ProposalInput.date("2027-02-30"));bad(()->ProposalInput.date("0000-01-01"));
    }
    @Test void rejectsUntrustedTotalsAndMassAssignment(){
        var line=Map.of("description","Synthetic","quantity","2","unitValue","3.25");
        var create=ProposalInput.create(Map.of("title"," Title ","items",List.of(line)));
        assertThat(create.terms().title()).isEqualTo("Title");
        assertThat(ProposalInput.calculate(create.terms()).total()).isEqualTo(new BigDecimal("6.50"));
        for(String key:List.of("total","subtotal","tax","freight","discountPercent","state","teamId","acceptedAt","version")){
            var m=new HashMap<String,Object>();m.put("title","X");m.put("items",List.of(line));m.put(key,"0");
            bad(()->ProposalInput.create(m));
        }
        bad(()->ProposalInput.create(Map.of("title","X","items",List.of(Map.of("description","X","quantity","1","unitValue","1","subtotal","9")))));
        bad(()->ProposalInput.create(Map.of("title","X","items",List.of())));
    }
    @Test void immutableItemsAndVersionInputs(){
        var lines=new ArrayList<>(List.of(line("1","2")));var terms=terms(lines,null);lines.clear();
        assertThat(terms.items()).hasSize(1);assertThrows(UnsupportedOperationException.class,()->terms.items().clear());
        bad(()->ProposalInput.revise(new Revise(0,0,State.DRAFT,terms)));
        bad(()->ProposalInput.revise(new Revise(-1,1,State.DRAFT,terms)));
        bad(()->ProposalInput.change(new ChangeState(0,1,State.DRAFT,State.ACCEPTED)));
        bad(()->ProposalInput.change(new ChangeState(0,1,State.DRAFT,State.DRAFT)));
        bad(()->ProposalInput.accept(new Accept(0,0)));
    }
    @Test void filtersAndMinimalReceipts(){
        bad(()->ProposalInput.filter(Map.of("teamId",UUID.randomUUID().toString())));
        bad(()->ProposalInput.filter(Map.of("limit","101")));bad(()->ProposalInput.filter(Map.of("state","INVALID")));
        assertThat(ProposalInput.filter(Map.of("q"," ALPHA ","state","DRAFT")).q()).isEqualTo("alpha");
        assertThat(Arrays.stream(Mutation.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList()).containsExactly("id","version","revision");
    }
}

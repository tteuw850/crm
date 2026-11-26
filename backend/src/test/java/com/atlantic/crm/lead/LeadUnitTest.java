package com.atlantic.crm.lead;
import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.lead.LeadModel.*;
class LeadUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    @Test void normalizesRequiredNameAndPhone(){
        var c=LeadInput.create(Map.of("name"," Synthetic ","phone","(37) 99999-1234","email"," TEST@EXAMPLE.TEST "));
        assertThat(c.name()).isEqualTo("Synthetic");assertThat(c.phone()).isEqualTo("+5537999991234");assertThat(c.email()).isEqualTo("test@example.test");
        bad(()->LeadInput.create(Map.of("name","Synthetic")));bad(()->LeadInput.phone("123"));bad(()->LeadInput.email("invalid"));
    }
    @Test void rejectsInjectionAndUnsupportedCommercialFields(){
        bad(()->LeadInput.create(Map.of("name","Name","phone","+5537999991234","assigneeId",UUID.randomUUID().toString())));
        bad(()->LeadInput.patch(Map.of("expectedVersion",0,"state","FINISHED")));
        bad(()->LeadInput.patch(Map.of("expectedVersion",0,"teamId",UUID.randomUUID().toString())));
        bad(()->LeadInput.claim(Map.of("expectedVersion",0,"assigneeId",UUID.randomUUID().toString())));
        bad(()->LeadInput.classification("Hot lead!"));bad(()->LeadInput.state("WON"));
    }
    @Test void strictVersionsAndExplicitNull(){
        bad(()->LeadInput.claim(Map.of("expectedVersion",-1)));bad(()->LeadInput.claim(Map.of("expectedVersion",0.5)));
        bad(()->LeadInput.link(Map.of("expectedVersion",0)));
        var map=new HashMap<String,Object>();map.put("expectedVersion",1);map.put("email",null);
        assertThat(LeadInput.patch(map).changes()).containsEntry("email",null);
        map.clear();map.put("expectedVersion",1);map.put("customerId",null);
        assertThat(LeadInput.link(map).customerId()).isNull();
    }
    @Test void queueFiltersNeverAcceptPersonalSearch(){
        bad(()->LeadInput.queue(Map.of("q","personal")));bad(()->LeadInput.queue(Map.of("teamId",UUID.randomUUID().toString())));
        bad(()->LeadInput.queue(Map.of("limit","101")));bad(()->LeadInput.filter(Map.of("assigneeId",UUID.randomUUID().toString())));
        assertThat(LeadInput.filter(Map.of("q","  ALPHA ","state","WAITING")).q()).isEqualTo("alpha");
    }
    @Test void queueAndReceiptDtoCannotExposeContent(){
        assertThat(Arrays.stream(QueueItem.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList())
            .containsExactly("id","teamId","version","createdAt");
        assertThat(Arrays.stream(Mutation.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList()).containsExactly("id","version");
    }
}

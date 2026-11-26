package com.atlantic.crm.customer;

import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.customer.CustomerDtos.*;

class CustomerUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    @Test void canonicalPhoneEmailAndDocuments(){
        assertThat(CustomerInput.email(" Example@EXAMPLE.TEST ")).isEqualTo("example@example.test");
        assertThat(CustomerInput.phone("(37) 99999-1234")).isEqualTo("+5537999991234");
        assertThat(CustomerInput.phone("+55 37 99999-1234")).isEqualTo("+5537999991234");
        assertThat(CustomerInput.document("529.982.247-25")).isEqualTo("52998224725");
        assertThat(CustomerInput.document("04.252.011/0001-10")).isEqualTo("04252011000110");
    }
    @Test void rejectsInvalidAndIncompatibleDocuments(){
        bad(()->CustomerInput.document("000.000.000-00"));bad(()->CustomerInput.document("52998224724"));
        bad(()->CustomerInput.document("04252011000111"));bad(()->CustomerInput.phone("123"));
        bad(()->CustomerInput.create(new Create(Kind.COMPANY,"Example",null,null,"52998224725",null,null)));
        bad(()->CustomerInput.create(new Create(Kind.PERSON,"Example",null,null,null,null,null)));
    }
    @Test void strictInputAndNoServerFieldInjection(){
        bad(()->CustomerInput.create(Map.of("kind","PERSON","name","Synthetic","email","a@example.test","ownerUserId",UUID.randomUUID().toString())));
        bad(()->CustomerInput.patch(Map.of("expectedVersion",0,"teamId",UUID.randomUUID().toString())));
        bad(()->CustomerInput.patch(Map.of("expectedVersion",-1,"name","Name")));
        bad(()->CustomerInput.patch(Map.of("expectedVersion",1.5,"name","Name")));
        bad(()->CustomerInput.create(Map.of("kind","PERSON","name"," ","email","a@example.test")));
        bad(()->CustomerInput.uf("XX"));bad(()->CustomerInput.text("a\nb",10,true));
    }
    @Test void optionalClearRemainsDistinctFromOmission(){
        Map<String,Object> p=new HashMap<>();p.put("expectedVersion",0);p.put("email",null);
        var patch=CustomerInput.patch(p);assertThat(patch.changes()).containsEntry("email",null).doesNotContainKey("phone");
        assertThatThrownBy(()->patch.changes().put("name","Injected")).isInstanceOf(UnsupportedOperationException.class);
    }
    @Test void validatesPaginationAndFavoritePayload(){
        assertThat(CustomerInput.filter(Map.of("q","  CUSTOMER ","limit","1","favoriteOnly","true")).q()).isEqualTo("customer");
        bad(()->CustomerInput.filter(Map.of("limit","101")));bad(()->CustomerInput.filter(Map.of("favoriteOnly","yes")));
        bad(()->CustomerInput.filter(Map.of("teamId",UUID.randomUUID().toString())));
        bad(()->CustomerInput.favorite(Map.of("expectedVersion",0,"favorite","true")));
        bad(()->CustomerInput.key("bad key"));bad(()->CustomerInput.uuid("1-1-1-1-1"));
    }
    @Test void mutationReceiptsDoNotContainCustomerPii(){
        var fields=Arrays.stream(Mutation.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
        assertThat(fields).containsExactly("id","version");
        var history=Arrays.stream(History.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
        assertThat(history).doesNotContain("oldValue","newValue","email","phone","document");
    }
}

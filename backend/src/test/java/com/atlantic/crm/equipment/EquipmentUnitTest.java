package com.atlantic.crm.equipment;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.atlantic.crm.equipment.EquipmentModel.*;
import com.atlantic.crm.identity.IdentityException;
class EquipmentUnitTest {
    final UUID customer=UUID.randomUUID();
    @Test void preservesSerialAndOptionalValue(){
        assertThat(EquipmentInput.register(new Register(customer," Model A "," Ab-01 ")))
            .isEqualTo(new Register(customer,"Model A","Ab-01"));
        assertThat(EquipmentInput.register(new Register(customer,"Model A",null)).serial()).isNull();
    }
    @Test void rejectsMalformedRegister(){
        for(Register r:new Register[]{new Register(null,"M",null),new Register(customer,null,null),
            new Register(customer," ",null),new Register(customer,"M"," "),new Register(customer,"M","a\nb"),
            new Register(customer,"x".repeat(121),null),new Register(customer,"M","x".repeat(129))})
            assertThatThrownBy(()->EquipmentInput.register(r)).isInstanceOf(IdentityException.class);
    }
    @Test void filterNormalizesOnlyModel(){
        assertThat(EquipmentInput.filter(new Filter(customer," MODEL "," S-01 ",10,null)))
            .isEqualTo(new Filter(customer,"model","S-01",10,null));
    }
    @Test void rejectsMissingFilterAndInvalidPage(){
        for(Filter f:new Filter[]{new Filter(null,null,null,10,null),new Filter(customer,null,null,0,null),
            new Filter(customer,null,null,101,null),new Filter(customer," ",null,10,null)})
            assertThatThrownBy(()->EquipmentInput.filter(f)).isInstanceOf(IdentityException.class);
    }
    @Test void validatesRegistrationKey(){
        assertThat(EquipmentInput.key("request-1")).isEqualTo("request-1");
        for(String k:new String[]{null,""," ","a b","a\n","x".repeat(129)})
            assertThatThrownBy(()->EquipmentInput.key(k)).isInstanceOf(IdentityException.class);
    }
}

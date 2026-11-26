package com.atlantic.crm.identity;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.identity.IdentityDtos.*;

class IdentityUnitTest {
    @Test void validatesAndNormalizesCreateUser() {
        UUID a=UUID.fromString("00000000-0000-4000-8000-000000000002");
        UUID b=UUID.fromString("00000000-0000-4000-8000-000000000001");
        var input=new CreateUser("  Example  ","  EMAIL@Example.Test ",null,List.of(a,b));
        assertThat(input.name()).isEqualTo("Example");
        assertThat(input.email()).isEqualTo("email@example.test");
        assertThat(input.teamIds()).containsExactly(b,a);
    }
    @Test void rejectsInvalidUserInputsAndVersions() {
        assertThrows(IdentityException.class,()->new CreateUser(" ","x@example.test",null,List.of()));
        assertThrows(IdentityException.class,()->new CreateUser("Valid","bad",null,List.of()));
        assertThrows(IdentityException.class,()->new PatchUser(-1,"Valid",null));
        assertThrows(IdentityException.class,()->new PatchUser(0,null,null));
        assertThrows(IdentityException.class,()->new AssignRole(0,null));
        assertThrows(IdentityException.class,()->new SetMembers(0,List.of(UUID.fromString("00000000-0000-4000-8000-000000000001"),UUID.fromString("00000000-0000-4000-8000-000000000001"))));
    }
    @Test void rejectsUnknownFieldsAndInvalidTypes() {
        assertThrows(IdentityException.class,()->IdentityInput.keys(Map.of("name","Name","passwordHash","x"),"name"));
        assertThrows(IdentityException.class,()->IdentityInput.expected(Map.of("expectedVersion",1.5)));
        assertThrows(IdentityException.class,()->IdentityInput.expected(Map.of("expectedVersion","1")));
        assertThrows(IdentityException.class,()->IdentityInput.bool(Map.of("active","true"),"active"));
        assertThrows(IdentityException.class,()->IdentityInput.uuid("1-1-1-1-1"));
        assertThrows(IdentityException.class,()->IdentityInput.en(Map.of("status","NOT_VALID"),"status",UserStatus.class,true));
    }
    @Test void validatesIdempotencyKeyAndPagination() {
        assertThat(IdentityInput.key("test-123")).isEqualTo("test-123");
        assertThrows(IdentityException.class,()->IdentityInput.key(null));
        assertThrows(IdentityException.class,()->IdentityInput.key("x".repeat(129)));
        assertThrows(IdentityException.class,()->IdentityInput.key("with space"));
        assertThat(IdentityInput.pageLimit(Map.of())).isEqualTo(50);
        assertThrows(IdentityException.class,()->IdentityInput.pageLimit(Map.of("limit","101")));
        assertThrows(IdentityException.class,()->IdentityInput.pageLimit(Map.of("limit","0")));
    }
    @Test void signedCursorRejectsAlteredBoundaryAndDifferentScope() {
        byte[] key=new byte[32]; Arrays.fill(key,(byte)42);
        IdentityCursor cursor=new IdentityCursor(key);
        UUID last=UUID.randomUUID();
        String token=cursor.encode("principal-A/filter-A",last);
        assertThat(cursor.decode("principal-A/filter-A",token)).isEqualTo(last);
        assertThat(cursor.decode("principal-A/filter-A",null)).isNull();
        assertThrows(IdentityException.class,()->cursor.decode("principal-B/filter-A",token));
        assertThrows(IdentityException.class,()->cursor.decode("principal-A/filter-B",token));
        assertThrows(IdentityException.class,()->cursor.decode("principal-A/filter-A",UUID.randomUUID()+token.substring(36)));
        assertThrows(IllegalArgumentException.class,()->new IdentityCursor(new byte[1]));
    }
    @Test void noCredentialFieldInViews() {
        assertThat(Arrays.stream(UserView.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName))
            .doesNotContain("passwordHash","authzVersion","token");
    }
}

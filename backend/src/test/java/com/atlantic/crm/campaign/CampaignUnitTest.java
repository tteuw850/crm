package com.atlantic.crm.campaign;
import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.campaign.CampaignModel.*;
class CampaignUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    static Map<String,Object> valid(){return new HashMap<>(Map.of("name"," Synthetic ","channel","TEST_CHANNEL","status","TEST_ACTIVE","startsOn","2026-11-01","endsOn","2026-11-30"));}
    @Test void validatesDateRangeAndRequiredFields(){
        assertThat(CampaignInput.create(valid()).data().name()).isEqualTo("Synthetic");
        var m=valid();m.put("endsOn","2026-10-01");bad(()->CampaignInput.create(m));m.put("endsOn","2026-11-31");bad(()->CampaignInput.create(m));
        m.remove("startsOn");bad(()->CampaignInput.create(m));
    }
    @Test void rejectsMassAssignmentAndInvalidCodes(){
        var m=valid();m.put("teamId",UUID.randomUUID().toString());bad(()->CampaignInput.create(m));m.remove("teamId");m.put("channel","not a code");bad(()->CampaignInput.create(m));
        bad(()->CampaignInput.patch(Map.of("expectedVersion",0,"owner",UUID.randomUUID().toString())));
    }
    @Test void validatesVersionAndOrigin(){
        assertThat(CampaignInput.link(Map.of("expectedVersion",0,"origin","  Synthetic origin  "))).isEqualTo(new Link(0,"Synthetic origin"));
        bad(()->CampaignInput.link(Map.of("expectedVersion",-1,"origin","x")));bad(()->CampaignInput.link(Map.of("expectedVersion",0,"origin","")));
        bad(()->CampaignInput.link(Map.of("expectedVersion",0,"origin","x","leadId",UUID.randomUUID().toString())));
    }
    @Test void filtersAreLiteralBoundedAndStrict(){
        assertThat(CampaignInput.filter(Map.of("q"," ALPHA ","activeOn","2026-11-30")).q()).isEqualTo("alpha");
        bad(()->CampaignInput.filter(Map.of("limit","101")));bad(()->CampaignInput.filter(Map.of("teamId",UUID.randomUUID().toString())));
        bad(()->CampaignInput.filter(Map.of("activeOn","2026-02-30")));
    }
    @Test void receiptsAndPageAreMinimalAndImmutable(){
        assertThat(Arrays.stream(Mutation.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList()).containsExactly("id","version");
        var source=new ArrayList<String>();source.add("x");var p=new Page<>(source,null);source.clear();assertThat(p.items()).containsExactly("x");assertThrows(UnsupportedOperationException.class,()->p.items().clear());
    }
}

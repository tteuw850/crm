package com.atlantic.crm.importcsv;
import com.atlantic.crm.identity.IdentityException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
class ImportUnitTest {
    static void bad(Runnable r){assertThat(assertThrows(IdentityException.class,r::run).status()).isEqualTo(400);}
    @Test void parsesBomQuotesCommaEscapeAndCrLf(){
        var r=CsvParser.parse("\uFEFFphone,name,email\r\n+12025550101,\"Synthetic, \"\"quoted\"\"\",TEST@example.test\r\n").getFirst();
        assertThat(r.row()).isEqualTo(2);assertThat(r.data().name()).isEqualTo("Synthetic, \"quoted\"");assertThat(r.data().email()).isEqualTo("test@example.test");
    }
    @Test void rejectsMalformedHeaderAndQuotes(){
        for(String c:List.of("name,name,phone\nA,B,+12025550101","name\nA","name,phone,unknown\nA,+12025550101,X","name,phone\n\"A,+12025550101","name,phone\nA\"B,+12025550101","name,phone\rA,+12025550101"))bad(()->CsvParser.parse(c));
    }
    @Test void validatesInternationalPhoneWithoutAssumingCountry(){
        assertThat(CsvParser.phone("+55 (37) 99999-1234")).isEqualTo("+5537999991234");
        assertThat(CsvParser.phone("+1 202 555 0101")).isEqualTo("+12025550101");
        for(String n:List.of("37999991234","+0123456789","+123","+5537123","+12025550101 ext 2","+1234567890123456"))bad(()->CsvParser.phone(n));
    }
    @Test void lineErrorsAreNumberedAndDoNotEchoInput(){
        var rows=CsvParser.parse("name,phone,document,email\nGood,+12025550101,,\nBad,123,,\nUnsupported,+12025550101,123,\nShort,+12025550101\nBadEmail,+12025550101,,bad");
        assertThat(rows).extracting(ImportModel.Parsed::row).containsExactly(2,3,4,5,6);
        assertThat(rows).extracting(ImportModel.Parsed::error).containsExactly(null,"INVALID_PHONE","UNSUPPORTED_FIELD","COLUMN_COUNT","INVALID_EMAIL");
        assertThat(rows.get(2).data()).isNull();
    }
    @Test void boundedInput(){
        bad(()->CsvParser.parse("name,phone\n"+"x".repeat(2049)+",+12025550101"));
        bad(()->CsvParser.parse("name,phone\n"+"A,+12025550101\n".repeat(251)));
        bad(()->CsvParser.parse("name,phone\n"+"x".repeat(CsvParser.MAX_BYTES)));
        bad(()->CsvParser.parse("name,phone\n"));
    }
    @Test void tokenAuthenticatesBindingAndPlan(){
        var t=new PreviewToken(new byte[32]);Instant now=Instant.parse("2026-11-26T15:00:00Z");String plan="a".repeat(64);
        String token=t.issue("actor",plan,now);assertThat(t.verify("actor",token)).isEqualTo(new PreviewToken.Claim(now.plusSeconds(600).getEpochSecond(),plan));
        assertThat(assertThrows(IdentityException.class,()->t.verify("other",token)).status()).isEqualTo(409);
        String tampered=token.substring(0,token.length()-1)+(token.endsWith("a")?"b":"a");
        assertThat(assertThrows(IdentityException.class,()->t.verify("actor",tampered)).status()).isEqualTo(409);
    }
}

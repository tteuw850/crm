package com.atlantic.crm.proposal;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static com.atlantic.crm.proposal.ProposalModel.*;

class ProposalPdfVisualTest {
    static final UUID ID=UUID.fromString("11111111-1111-4111-8111-111111111111");
    static Revision fixture(int count){
        var items=new ArrayList<LineInput>();
        String symbols="Revisão, ação, café, peça nº 42 — 25 °C • ± 0,5 µm • € £ ¥ ₽ ₹ Ω Ж → ✓";
        for(int i=1;i<=count;i++)items.add(new LineInput(i==count&&count>1?"Descrição extensa: "+("pulverização agrícola, conexão e revisão técnica. ").repeat(4)+"FIM "+i:
            "Produto "+i+" — "+symbols,new BigDecimal("2.500"),new BigDecimal("120.00")));
        var t=ProposalInput.calculate(new Terms("Proposta técnica — manutenção e peças",LocalDate.of(2027,1,15),items,new BigDecimal("10.75")));
        return new Revision(1,t,Instant.parse("2026-12-04T15:00:00Z"),ID);
    }
    @Test void singleAndMultiPageUnicodeFixtures()throws Exception{
        var dir=Path.of("target","proposal-pdf-visual");Files.createDirectories(dir);
        for(int count:new int[]{2,100}){
            var r=fixture(count);
            byte[] b=ProposalPdf.render(ID,r);
            assertThat(b).isEqualTo(ProposalPdf.render(ID,r));
            String raw=new String(b,java.nio.charset.StandardCharsets.ISO_8859_1);
            assertThat(raw).startsWith("%PDF-1.4").contains("/FontFile2","/CIDFontType2","/ToUnicode");
            assertThat(raw).contains(count==2?"/Count 1 ":"/Count ");
            Files.write(dir.resolve(count==2?"single.pdf":"multi.pdf"),b);
        }
        var max=ProposalInput.calculate(new Terms("Valores no limite do contrato",null,List.of(new LineInput("Item limite",new BigDecimal("1"),new BigDecimal("9999999999999999.99")),new LineInput("Quantidade máxima",new BigDecimal("999999999.999"),BigDecimal.ZERO)),BigDecimal.ZERO));
        var b=ProposalPdf.render(ID,new Revision(2,max,Instant.parse("2026-12-04T15:00:00Z"),ID));
        Files.write(dir.resolve("max.pdf"),b);
        assertThat(ProposalPdf.render(ID,fixture(2))).isNotEqualTo(ProposalPdf.render(ID,fixture(100)));
    }
    @Test void unsupportedGlyphFailsExplicitly(){
        var t=ProposalInput.calculate(new Terms("漢字",null,List.of(new LineInput("item",BigDecimal.ONE,BigDecimal.ONE)),BigDecimal.ZERO));
        assertThatThrownBy(()->ProposalPdf.render(ID,new Revision(1,t,Instant.EPOCH,ID))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class)
            .satisfies(e->assertThat(((com.atlantic.crm.identity.IdentityException)e).status()).isEqualTo(422));
    }

    @Test void commercialV3SingleAndMultiPage()throws Exception{
        var dir=Path.of("target","proposal-commercial-v3-visual");Files.createDirectories(dir);
        for(int count:new int[]{2,100}){
            var legacy=fixture(count);var t=legacy.terms();
            var payment=count==2?new Payment(PaymentKind.INSTALLMENTS,12,null):new Payment(PaymentKind.CUSTOM,null,("Condição de pagamento à vista, confirmação agrícola e manutenção técnica. ").repeat(3));
            var r=new Revision(3,new Calculated(t.title(),t.validUntil(),t.items(),t.subtotal(),t.discount(),t.total(),payment),legacy.createdAt(),legacy.createdBy(),123456789L);
            byte[] b=ProposalPdf.render(ID,r,ProposalPdf.COMMERCIAL);
            assertThat(b).isEqualTo(ProposalPdf.render(ID,r,ProposalPdf.COMMERCIAL));
            assertThat(b).isNotEqualTo(ProposalPdf.render(ID,r,ProposalPdf.FORMAT));
            assertThat(new String(b,java.nio.charset.StandardCharsets.ISO_8859_1)).contains("/FontFile2","/ToUnicode","/CIDFontType2");
            Files.write(dir.resolve(count==2?"commercial-single.pdf":"commercial-multi.pdf"),b);
            System.out.println("COMMERCIAL_V3_SHA "+count+" "+ProposalPdf.digest(b));
        }
    }
}

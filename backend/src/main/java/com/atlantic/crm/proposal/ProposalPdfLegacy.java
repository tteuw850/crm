package com.atlantic.crm.proposal;

import java.io.ByteArrayOutputStream;
import java.nio.charset.*;
import java.math.BigDecimal;
import java.util.*;
import static com.atlantic.crm.proposal.ProposalModel.*;

/** Deterministic, local PDF of the immutable revision. No provider, URL, filesystem or client totals.
 * Uses the standard PDF Courier WinAnsi font; unsupported glyphs fail explicitly, never silently replace.
 */
final class ProposalPdfLegacy {
    private static final Charset TEXT=Charset.forName("windows-1252");
    private static final int WIDTH=88, LINES=46;
    private ProposalPdfLegacy(){}
    static byte[] render(UUID id,Revision revision){
        var terms=revision.terms();
        List<String> lines=new ArrayList<>();
        add(lines,"Proposta comercial - Atlantic Drones");
        add(lines,"DOCUMENTO DE LABORATÓRIO - NÃO ENVIADO");
        add(lines,"Identificador: "+id);
        add(lines,"Revisão: "+revision.revision()+" | Criada: "+revision.createdAt());
        add(lines,"Título: "+terms.title());
        add(lines,"Validade: "+(terms.validUntil()==null?"Não informada":terms.validUntil()));
        add(lines,"");
        int i=0;
        for(Item item:terms.items()){
            add(lines,(++i)+". "+item.description());
            add(lines,"   Quantidade: "+item.quantity().toPlainString()+" | Unitário: "+money(item.unitValue()));
            add(lines,"   Subtotal: "+money(item.subtotal()));
            add(lines,"");
        }
        add(lines,"Subtotal: "+money(terms.subtotal()));
        add(lines,"Desconto absoluto: "+money(terms.discount()));
        add(lines,"TOTAL: "+money(terms.total()));
        add(lines,"Valores da revisão persistida; não representa faturamento ou aceite digital.");
        List<List<String>> pages=new ArrayList<>();
        for(int start=0;start<lines.size();start+=LINES)pages.add(lines.subList(start,Math.min(lines.size(),start+LINES)));
        var objects=new ArrayList<byte[]>();
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        StringBuilder kids=new StringBuilder();
        for(int p=0;p<pages.size();p++)kids.append(4+2*p).append(" 0 R ");
        objects.add(ascii("<< /Type /Pages /Count "+pages.size()+" /Kids ["+kids+"] >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>"));
        for(int p=0;p<pages.size();p++){
            int content=5+2*p;
            objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents "+content+" 0 R >>"));
            StringBuilder stream=new StringBuilder("BT /F1 10 Tf 15 TL 33 795 Td\n");
            for(String line:pages.get(p))stream.append("<").append(hex(line)).append("> Tj T*\n");
            stream.append("ET\nBT /F1 9 Tf 33 32 Td <").append(hex("Revisão "+revision.revision()+" | Página "+(p+1)+"/"+pages.size())).append("> Tj ET\n");
            byte[] bytes=ascii(stream.toString());
            var obj=new ByteArrayOutputStream();
            obj.writeBytes(ascii("<< /Length "+bytes.length+" >>\nstream\n"));
            obj.writeBytes(bytes);obj.writeBytes(ascii("endstream"));
            objects.add(obj.toByteArray());
        }
        var pdf=new ByteArrayOutputStream();
        pdf.writeBytes(ascii("%PDF-1.4\n"));pdf.writeBytes(new byte[]{37,(byte)0xe2,(byte)0xe3,(byte)0xcf,(byte)0xd3,10});
        List<Integer> offsets=new ArrayList<>();offsets.add(0);
        for(int n=0;n<objects.size();n++){offsets.add(pdf.size());pdf.writeBytes(ascii((n+1)+" 0 obj\n"));pdf.writeBytes(objects.get(n));pdf.writeBytes(ascii("\nendobj\n"));}
        int xref=pdf.size();pdf.writeBytes(ascii("xref\n0 "+offsets.size()+"\n0000000000 65535 f \n"));
        for(int n=1;n<offsets.size();n++)pdf.writeBytes(ascii(String.format(Locale.ROOT,"%010d 00000 n \n",offsets.get(n))));
        pdf.writeBytes(ascii("trailer\n<< /Size "+offsets.size()+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n"));
        return pdf.toByteArray();
    }
    private static String money(BigDecimal n){return "BRL "+n.toPlainString();}
    private static byte[] ascii(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    private static String hex(String s){
        if(!TEXT.newEncoder().canEncode(s))throw new com.atlantic.crm.identity.IdentityException(422,"DOCUMENT_GLYPH_UNSUPPORTED");
        return HexFormat.of().formatHex(s.getBytes(TEXT));
    }
    private static void add(List<String> lines,String text){
        if(!TEXT.newEncoder().canEncode(text))throw new com.atlantic.crm.identity.IdentityException(422,"DOCUMENT_GLYPH_UNSUPPORTED");
        if(text.isEmpty()){lines.add("");return;}
        String rest=text;
        while(rest.length()>WIDTH){int end=rest.lastIndexOf(' ',WIDTH);if(end<1)end=WIDTH;
            lines.add(rest.substring(0,end));rest=rest.substring(end).stripLeading();}
        lines.add(rest);
    }
}

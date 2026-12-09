package com.atlantic.crm.proposal;

import com.atlantic.crm.identity.IdentityException;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;
import java.util.zip.DeflaterOutputStream;
import static com.atlantic.crm.proposal.ProposalModel.*;

/** Versioned, deterministic PDF 1.4, embedded licensed DejaVu Sans and searchable Unicode.
 * No system font fallback, network, or client-supplied total. */
final class ProposalPdf {
    static final String FORMAT="UNICODE_V2", LEGACY="LEGACY_V1", COMMERCIAL="COMMERCIAL_V3";
    private static final String FONT_PATH="/proposal-fonts/DejaVuSans.ttf";
    private static final String FONT_SHA="b4c632e3cdf9acc7f28758fb5a323c8524d7fc6660d46904d9b6cbe2809c419c";
    private static final int LEFT=36, RIGHT=559, BOTTOM=69;
    private static final FontRenderContext FRC=new FontRenderContext(new AffineTransform(),true,true);
    private static final String NAVY="0.09 0.17 0.25", TEAL="0.06 0.39 0.40", INK="0.13 0.19 0.23", MUTED="0.34 0.40 0.45", LINE="0.84 0.88 0.90";
    private ProposalPdf(){}
    static byte[] render(UUID id,Revision revision){return new Layout(id,revision).render();}
    static byte[] render(UUID id,Revision revision,String format){
        return switch(format){case LEGACY->ProposalPdfLegacy.render(id,revision);case FORMAT->render(id,revision);case COMMERCIAL->new Layout(id,revision,true).render();default->throw ProposalErrors.unavailable();};
    }
    static String digest(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(java.security.NoSuchAlgorithmException e){throw ProposalErrors.unavailable();}
    }
    private static byte[] ascii(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    private static String number(double n){return String.format(Locale.ROOT,"%.3f",n);}
    private static byte[] zip(byte[] bytes){
        try{var out=new ByteArrayOutputStream();try(var z=new DeflaterOutputStream(out)){z.write(bytes);}return out.toByteArray();}
        catch(IOException e){throw ProposalErrors.unavailable();}
    }
    private static byte[] stream(byte[] bytes,String extra){
        var out=new ByteArrayOutputStream();
        out.writeBytes(ascii("<< /Length "+bytes.length+" "+extra+" >>\nstream\n"));out.writeBytes(bytes);out.writeBytes(ascii("\nendstream"));
        return out.toByteArray();
    }
    private static byte[] fontBytes(){
        try(InputStream in=ProposalPdf.class.getResourceAsStream(FONT_PATH)){
            if(in==null)throw ProposalErrors.unavailable();
            byte[] b=in.readNBytes(2_000_001);
            if(b.length>2_000_000||!digest(b).equals(FONT_SHA))throw ProposalErrors.unavailable();
            return b;
        }catch(IOException e){throw ProposalErrors.unavailable();}
    }
    private static final class UnicodeFont {
        final byte[] bytes=fontBytes();
        final Font font;
        final Map<Integer,Glyph> glyphs=new LinkedHashMap<>();
        record Glyph(int cid,int gid,int width){}
        UnicodeFont(){try{font=Font.createFont(Font.TRUETYPE_FONT,new ByteArrayInputStream(bytes)).deriveFont(1000f);}
            catch(IOException|java.awt.FontFormatException e){throw ProposalErrors.unavailable();}}
        Glyph glyph(int cp){
            return glyphs.computeIfAbsent(cp,c->{
                // Explicitly fail instead of showing replacement characters or unshaped RTL text.
                byte dir=Character.getDirectionality(c);
                if(!font.canDisplay(c)||Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||
                    dir==Character.DIRECTIONALITY_RIGHT_TO_LEFT||dir==Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC||
                    Character.getType(c)==Character.NON_SPACING_MARK||Character.getType(c)==Character.COMBINING_SPACING_MARK)
                    throw new IdentityException(422,"DOCUMENT_GLYPH_UNSUPPORTED");
                char[] chars=Character.toChars(c);
                var gv=font.layoutGlyphVector(FRC,chars,0,chars.length,Font.LAYOUT_LEFT_TO_RIGHT);
                if(gv.getNumGlyphs()!=1||gv.getGlyphCode(0)==font.getMissingGlyphCode()||glyphs.size()>=65534)
                    throw new IdentityException(422,"DOCUMENT_GLYPH_UNSUPPORTED");
                return new Glyph(glyphs.size()+1,gv.getGlyphCode(0),Math.round(gv.getGlyphMetrics(0).getAdvanceX()));
            });
        }
        String normal(String text){return Normalizer.normalize(text,Normalizer.Form.NFC);}
        double width(String text,double size){return normal(text).codePoints().mapToDouble(c->glyph(c).width()*size/1000).sum();}
        String hex(String text){
            StringBuilder b=new StringBuilder();
            normal(text).codePoints().forEach(c->b.append(String.format(Locale.ROOT,"%04X",glyph(c).cid())));
            return b.toString();
        }
        List<String> wrap(String input,double size,double max){
            String s=normal(input);List<String> result=new ArrayList<>();
            if(s.isEmpty())return List.of("");
            while(!s.isEmpty()){
                int end=0,space=-1;double used=0;
                while(end<s.length()){
                    int c=s.codePointAt(end),n=Character.charCount(c);double w=glyph(c).width()*size/1000;
                    if(used+w>max&&end>0)break;
                    if(w>max)throw new IdentityException(422,"DOCUMENT_LAYOUT_UNSUPPORTED");
                    if(c==' ')space=end;
                    used+=w;end+=n;
                }
                if(end<s.length()&&space>0)end=space;
                result.add(s.substring(0,end).stripTrailing());s=s.substring(end).stripLeading();
            }
            return result;
        }
        byte[] cidMap(){
            byte[] b=new byte[2*(glyphs.size()+1)];
            for(Glyph g:glyphs.values()){b[2*g.cid()]=(byte)(g.gid()>>>8);b[2*g.cid()+1]=(byte)g.gid();}
            return b;
        }
        String widths(){StringBuilder b=new StringBuilder("[1 [");for(Glyph g:glyphs.values())b.append(g.width()).append(' ');return b.append("]]").toString();}
        byte[] toUnicode(){
            var b=new StringBuilder("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n/CMapName /ProposalUnicode def\n/CMapType 2 def\n1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
            var pairs=new ArrayList<>(glyphs.entrySet());
            for(int i=0;i<pairs.size();i+=100){int end=Math.min(i+100,pairs.size());b.append(end-i).append(" beginbfchar\n");
                for(var e:pairs.subList(i,end)){
                    b.append(String.format(Locale.ROOT,"<%04X> <",e.getValue().cid()));
                    b.append(HexFormat.of().formatHex(new String(Character.toChars(e.getKey())).getBytes(StandardCharsets.UTF_16BE))).append(">\n");
                }b.append("endbfchar\n");}
            return ascii(b.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n").toString());
        }
    }
    private static final class Layout {
        final UUID id;final Revision revision;final UnicodeFont font=new UnicodeFont();final boolean commercial;
        final List<StringBuilder> pages=new ArrayList<>();StringBuilder page;double y;
        Layout(UUID id,Revision revision){this(id,revision,false);}
        Layout(UUID id,Revision revision,boolean commercial){this.id=Objects.requireNonNull(id);this.revision=Objects.requireNonNull(revision);this.commercial=commercial;if(commercial&&(revision.commercialNumber()==null||revision.terms().payment()==null||revision.terms().validUntil()==null))throw ProposalErrors.unavailable();}
        void text(double x,double y,double size,String color,String s){
            if(x<LEFT-1||x+font.width(s,size)>RIGHT+0.5||y<30||y>815)
                throw new IdentityException(422,"DOCUMENT_LAYOUT_UNSUPPORTED");
            page.append(color).append(" rg BT /F1 ").append(number(size)).append(" Tf 1 0 0 1 ").append(number(x)).append(' ').append(number(y)).append(" Tm <").append(font.hex(s)).append("> Tj ET\n");
        }
        void right(double x,double y,double size,String color,String s){text(x-font.width(s,size),y,size,color,s);}
        void line(double x1,double y1,double x2,double y2){page.append(LINE).append(" RG 0.5 w ").append(number(x1)).append(' ').append(number(y1)).append(" m ").append(number(x2)).append(' ').append(number(y2)).append(" l S\n");}
        void rect(double x,double y,double w,double h,String color){page.append(color).append(" rg ").append(number(x)).append(' ').append(number(y)).append(' ').append(number(w)).append(' ').append(number(h)).append(" re f\n");}
        void start(boolean first){
            page=new StringBuilder();pages.add(page);
            rect(LEFT,767,RIGHT-LEFT,48,NAVY);
            text(LEFT+13,795,16,"1 1 1","ATLANTIC DRONES");
            text(LEFT+13,778,9,"1 1 1","PROPOSTA COMERCIAL  /  LABORATÓRIO");
            right(RIGHT-13,795,10,"1 1 1","Revisão "+revision.revision());
            text(LEFT,747,9,MUTED,commercial?"Proposta nº "+revision.commercialNumber()+"  |  ID: "+id:"ID: "+id);
            y=727;
            if(first){
                for(String s:font.wrap(revision.terms().title(),17,RIGHT-LEFT)){text(LEFT,y,17,INK,s);y-=22;}
                text(LEFT,y,9,MUTED,"Criada: "+revision.createdAt()+"   |   Validade: "+(revision.terms().validUntil()==null?"Não informada":revision.terms().validUntil()));y-=23;
            }else{ text(LEFT,y,10,MUTED,"Continuação da proposta");y-=20;}
            header();
        }
        void header(){
            rect(LEFT,y-22,RIGHT-LEFT,22,TEAL);
            text(LEFT+7,y-14,9,"1 1 1","Nº");text(LEFT+32,y-14,9,"1 1 1","Produto / descrição");
            right(325,y-14,9,"1 1 1","Qtd.");right(438,y-14,9,"1 1 1","Valor unit.");
            right(RIGHT-7,y-14,9,"1 1 1","Subtotal");y-=22;
        }
        void row(int idx,Item item){
            List<String> description=font.wrap(item.description(),9,195);
            double height=Math.max(27,description.size()*13+12);
            if(y-height<BOTTOM)start(false);
            if(y-height<BOTTOM)throw new IdentityException(422,"DOCUMENT_LAYOUT_UNSUPPORTED");
            if(idx%2==0)rect(LEFT,y-height,RIGHT-LEFT,height,"0.96 0.98 0.98");
            text(LEFT+7,y-14,8,MUTED,Integer.toString(idx));
            for(int i=0;i<description.size();i++)text(LEFT+32,y-14-13*i,9,INK,description.get(i));
            // Monetary columns have independent fixed widths, shrink only when needed.
            cell(268,325,y-14,8,item.quantity().toPlainString());
            cell(330,438,y-14,8,money(item.unitValue()));cell(443,RIGHT-7,y-14,8,money(item.subtotal()));
            line(LEFT,y-height,RIGHT,y-height);y-=height;
        }
        void cell(double min,double end,double baseline,double size,String value){
            double w=font.width(value,size);if(w>end-min)size=size*(end-min)/w;
            if(size<6.5)throw new IdentityException(422,"DOCUMENT_LAYOUT_UNSUPPORTED");
            right(end,baseline,size,INK,value);
        }
        void summary(){
            if(y-(commercial?200:116)<BOTTOM)start(false);
            y-=15;var t=revision.terms();
            text(LEFT,y,10,MUTED,"Condições da revisão");text(LEFT,y-15,9,INK,"Validade: "+(t.validUntil()==null?"Não informada":t.validUntil()));
            text(LEFT,y-30,9,INK,"Desconto absoluto registrado em BRL.");
            text(330,y,9,MUTED,"Subtotal");cell(400,RIGHT,y,9,money(t.subtotal()));
            text(330,y-17,9,MUTED,"Desconto");cell(400,RIGHT,y-17,9,money(t.discount()));
            rect(320,y-57,RIGHT-320,28,TEAL);text(330,y-47,11,"1 1 1","TOTAL");
            String total=money(t.total());double size=Math.min(12,174/font.width(total,1));right(RIGHT-8,y-47,size,"1 1 1",total);
            text(LEFT,y-78,8,MUTED,"Documento de laboratório, não enviado. Não representa faturamento ou aceite digital.");
            if(commercial){Payment p=t.payment();String condition=switch(p.kind()){case CASH->"À vista";case INSTALLMENTS->"Parcelado em "+p.installments()+" parcelas";case CUSTOM->"Personalizado: "+p.details();};
                int n=0;for(String s:font.wrap("Pagamento: "+condition,9,RIGHT-LEFT)){text(LEFT,y-97-13*n++,9,INK,s);}}
        }
        byte[] render(){
            start(true);int i=0;for(Item item:revision.terms().items())row(++i,item);summary();
            int count=pages.size();
            for(int n=0;n<count;n++){
                page=pages.get(n);line(LEFT,55,RIGHT,55);
                text(LEFT,39,8,MUTED,"Snapshot imutável • Valores em BRL");
                right(RIGHT,39,8,MUTED,"Revisão "+revision.revision()+"  |  Página "+(n+1)+"/"+count);
            }
            var objects=new ArrayList<byte[]>();
            objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
            StringBuilder kids=new StringBuilder();for(int p=0;p<count;p++)kids.append(9+2*p).append(" 0 R ");
            objects.add(ascii("<< /Type /Pages /Count "+count+" /Kids ["+kids+"] >>"));
            objects.add(ascii("<< /Type /Font /Subtype /Type0 /BaseFont /DejaVuSans /Encoding /Identity-H /DescendantFonts [4 0 R] /ToUnicode 8 0 R >>"));
            objects.add(ascii("<< /Type /Font /Subtype /CIDFontType2 /BaseFont /DejaVuSans /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> /FontDescriptor 5 0 R /DW 1000 /W "+font.widths()+" /CIDToGIDMap 7 0 R >>"));
            objects.add(ascii("<< /Type /FontDescriptor /FontName /DejaVuSans /Flags 32 /FontBBox [-1021 -463 1794 1233] /ItalicAngle 0 /Ascent 928 /Descent -236 /CapHeight 729 /StemV 80 /FontFile2 6 0 R >>"));
            objects.add(stream(zip(font.bytes),"/Filter /FlateDecode /Length1 "+font.bytes.length));
            objects.add(stream(zip(font.cidMap()),"/Filter /FlateDecode"));
            objects.add(stream(zip(font.toUnicode()),"/Filter /FlateDecode"));
            for(int p=0;p<count;p++){
                objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents "+(10+2*p)+" 0 R >>"));
                objects.add(stream(zip(ascii(pages.get(p).toString())),"/Filter /FlateDecode"));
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
        String money(BigDecimal n){return "R$ "+n.toPlainString().replace('.',',');}
    }
}

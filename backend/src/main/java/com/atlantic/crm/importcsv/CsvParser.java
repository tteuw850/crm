package com.atlantic.crm.importcsv;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.atlantic.crm.importcsv.ImportModel.*;
import static com.atlantic.crm.importcsv.ImportErrors.*;
final class CsvParser {
    static final int MAX_BYTES=48*1024,MAX_ROWS=250,MAX_FIELD=2048;
    private static final Set<String> HEADERS=Set.of("name","phone","email","document","city","state","origin","campaign_id","interest");
    private static final Set<String> UNSUPPORTED=Set.of("document","city","state","campaign_id");
    private CsvParser(){}
    static List<Parsed> parse(String csv){
        if(csv==null||csv.length()>MAX_BYTES||!StandardCharsets.UTF_8.newEncoder().canEncode(csv)||csv.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw bad();
        List<List<String>> records=records(csv.startsWith("\uFEFF")?csv.substring(1):csv);
        if(records.size()<2)throw bad();var header=records.getFirst();
        if(!HEADERS.containsAll(header)||new HashSet<>(header).size()!=header.size()||!header.containsAll(Set.of("name","phone")))throw bad();
        List<Parsed> out=new ArrayList<>();
        for(int i=1;i<records.size();i++){
            var fields=records.get(i);int row=i+1;
            if(fields.size()!=header.size()){out.add(new Parsed(row,null,"COLUMN_COUNT"));continue;}
            Map<String,String> m=new HashMap<>();for(int k=0;k<header.size();k++)m.put(header.get(k),fields.get(k));
            if(UNSUPPORTED.stream().anyMatch(k->m.containsKey(k)&&!m.get(k).isBlank())){out.add(new Parsed(row,null,"UNSUPPORTED_FIELD"));continue;}
            try{out.add(new Parsed(row,new LeadRow(text(m.get("name"),120,true),phone(m.get("phone")),email(m.get("email")),text(m.get("interest"),120,false),text(m.get("origin"),120,false)),null));}
            catch(com.atlantic.crm.identity.IdentityException e){out.add(new Parsed(row,null,e.code()));}
        }
        return List.copyOf(out);
    }
    private static String text(String raw,int max,boolean required){
        if(raw==null||raw.isBlank()){if(required)throw invalid("REQUIRED_FIELD");return null;}
        if(raw.codePoints().anyMatch(Character::isISOControl))throw invalid("INVALID_TEXT");
        String s=raw.strip();if(s.length()>max)throw invalid("INVALID_TEXT");return s;
    }
    static String phone(String raw){
        String s=text(raw,40,true);if(!s.matches("\\+[0-9(). -]+"))throw invalid("INVALID_PHONE");
        String d=s.replaceAll("[^0-9]","");
        if(!d.matches("[1-9][0-9]{7,14}")||(d.startsWith("55")&&d.length()!=12&&d.length()!=13))throw invalid("INVALID_PHONE");return "+"+d;
    }
    private static String email(String raw){
        String s=text(raw,254,false);if(s==null)return null;s=s.toLowerCase(Locale.ROOT);
        if(s.length()>254||!s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))throw invalid("INVALID_EMAIL");return s;
    }
    private enum Mode {START,PLAIN,QUOTED,CLOSED}
    private static List<List<String>> records(String s){
        List<List<String>> rows=new ArrayList<>();List<String> row=new ArrayList<>();StringBuilder field=new StringBuilder();Mode mode=Mode.START;
        boolean pending=false;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);pending=true;
            if(mode==Mode.QUOTED){
                if(c=='"'){if(i+1<s.length()&&s.charAt(i+1)=='"'){append(field,'"');i++;}else mode=Mode.CLOSED;}
                else append(field,c);
                continue;
            }
            if(c==','||c=='\n'||c=='\r'){
                if(c=='\r'){if(i+1>=s.length()||s.charAt(i+1)!='\n')throw bad();i++;}
                row.add(field.toString());if(row.size()>HEADERS.size())throw bad();
                field.setLength(0);mode=Mode.START;
                if(c!=','){add(rows,row);row=new ArrayList<>();pending=false;}
            }else if(c=='"'){if(mode!=Mode.START)throw bad();mode=Mode.QUOTED;}
            else{if(mode==Mode.CLOSED)throw bad();append(field,c);mode=Mode.PLAIN;}
        }
        if(mode==Mode.QUOTED)throw bad();
        if(pending){row.add(field.toString());if(row.size()>HEADERS.size())throw bad();add(rows,row);}
        return rows;
    }
    private static void append(StringBuilder s,char c){if(s.length()>=MAX_FIELD)throw bad();s.append(c);}
    private static void add(List<List<String>> rows,List<String> row){if(rows.size()>=MAX_ROWS+1)throw bad();rows.add(List.copyOf(row));}
}

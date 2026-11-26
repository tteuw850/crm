package com.atlantic.crm.opportunity;
import java.math.*;
import java.time.*;
import java.util.*;
import static com.atlantic.crm.opportunity.OpportunityModel.*;
import static com.atlantic.crm.opportunity.OpportunityErrors.*;
final class OpportunityInput {
    private OpportunityInput(){}
    static final Set<String> FIELDS=Set.of("title","estimatedValue","expectedCloseDate","nextAction","nextActionDate");
    static void keys(Map<String,?> m,Set<String> allowed){if(m==null||!allowed.containsAll(m.keySet()))throw bad();}
    static Set<String> plus(String... extra){Set<String> s=new HashSet<>(FIELDS);s.addAll(List.of(extra));return s;}
    static String text(Object v,int max,boolean required){
        if(v==null&&!required)return null;
        if(!(v instanceof String raw))throw bad();String s=raw.strip();
        if(s.isEmpty()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw bad();return s;
    }
    static String code(Object v,boolean required){String s=text(v,64,required);if(s!=null&&!s.matches("[A-Za-z0-9_-]{1,64}"))throw bad();return s;}
    static BigDecimal money(Object v){
        if(v==null)return null;
        if(!(v instanceof String||v instanceof BigDecimal||v instanceof Integer||v instanceof Long||v instanceof BigInteger))throw bad();
        String s=v instanceof BigDecimal b?b.toPlainString():v.toString();
        if(!s.matches("[0-9]{1,16}(\\.[0-9]{1,2})?"))throw bad();
        try{return new BigDecimal(s).setScale(2,RoundingMode.UNNECESSARY);}catch(ArithmeticException|NumberFormatException e){throw bad();}
    }
    static LocalDate date(Object v){
        if(v==null)return null;
        String s=v instanceof LocalDate d?d.toString():text(v,10,true);
        if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw bad();
        try{LocalDate d=LocalDate.parse(s);if(d.getYear()<1)throw bad();return d;}catch(java.time.format.DateTimeParseException e){throw bad();}
    }
    static UUID uuid(Object v,boolean required){
        if(v==null&&!required)return null;if(v instanceof UUID u)return u;
        if(!(v instanceof String s))throw bad();try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}catch(IllegalArgumentException ex){throw bad();}
    }
    static long version(Object v){if(!(v instanceof Integer||v instanceof Long||v instanceof Short||v instanceof Byte))throw bad();long n=((Number)v).longValue();version(n);return n;}
    static void version(long v){if(v<0)throw bad();}
    static String key(String k){if(k==null||!k.matches("[!-~]{1,128}"))throw bad();return k;}
    static Outcome outcome(Object v){if(v instanceof Outcome o)return o;if(!(v instanceof String s))throw bad();try{return Outcome.valueOf(s);}catch(IllegalArgumentException e){throw bad();}}
    static Data data(Data d){if(d==null)throw bad();Data n=new Data(text(d.title(),120,true),money(d.estimatedValue()),date(d.expectedCloseDate()),text(d.nextAction(),240,false),date(d.nextActionDate()));if(n.nextAction()==null&&n.nextActionDate()!=null)throw bad();return n;}
    static Data data(Map<String,?> m){return data(new Data(text(m.get("title"),120,true),money(m.get("estimatedValue")),date(m.get("expectedCloseDate")),text(m.get("nextAction"),240,false),date(m.get("nextActionDate"))));}
    static Create create(Map<String,?> m){keys(m,plus("stage","assigneeId","customerId","leadId"));return new Create(data(m),code(m.get("stage"),true),uuid(m.get("assigneeId"),false),uuid(m.get("customerId"),false),uuid(m.get("leadId"),false));}
    static Create create(Create c){if(c==null)throw bad();return new Create(data(c.data()),code(c.stage(),true),c.assigneeId(),c.customerId(),c.leadId());}
    static Patch patch(Map<String,?> m){
        keys(m,plus("expectedVersion"));Map<String,Object> changes=new TreeMap<>();m.forEach((k,v)->{if(!k.equals("expectedVersion"))changes.put(k,v);});
        return patch(new Patch(version(m.get("expectedVersion")),changes));
    }
    static Patch patch(Patch p){
        if(p==null||p.changes().isEmpty())throw bad();version(p.expectedVersion());keys(p.changes(),FIELDS);
        Map<String,Object> n=new TreeMap<>();p.changes().forEach((k,v)->n.put(k,switch(k){
            case "title"->text(v,120,true);case "estimatedValue"->money(v);case "expectedCloseDate","nextActionDate"->date(v);
            case "nextAction"->text(v,240,false);default->throw bad();}));return new Patch(p.expectedVersion(),n);
    }
    static Data merge(View v,Patch p){Map<String,Object> c=p.changes();return data(new Data((String)c.getOrDefault("title",v.title()),
        (BigDecimal)c.getOrDefault("estimatedValue",v.estimatedValue()),(LocalDate)c.getOrDefault("expectedCloseDate",v.expectedCloseDate()),
        (String)c.getOrDefault("nextAction",v.nextAction()),(LocalDate)c.getOrDefault("nextActionDate",v.nextActionDate())));}
    static Assign assign(Map<String,?> m){keys(m,Set.of("expectedVersion","assigneeId"));return new Assign(version(m.get("expectedVersion")),uuid(m.get("assigneeId"),true));}
    static Links links(Map<String,?> m){keys(m,Set.of("expectedVersion","customerId","leadId"));if(!m.containsKey("customerId")||!m.containsKey("leadId"))throw bad();return new Links(version(m.get("expectedVersion")),uuid(m.get("customerId"),false),uuid(m.get("leadId"),false));}
    static Move move(Map<String,?> m){keys(m,Set.of("expectedVersion","fromStage","toStage"));return move(new Move(version(m.get("expectedVersion")),code(m.get("fromStage"),true),code(m.get("toStage"),true)));}
    static Move move(Move m){if(m==null)throw bad();version(m.expectedVersion());String from=code(m.fromStage(),true),to=code(m.toStage(),true);if(from.equals(to))throw bad();return new Move(m.expectedVersion(),from,to);}
    static Close close(Map<String,?> m){keys(m,Set.of("expectedVersion","fromStage","outcome","lossReason"));return close(new Close(version(m.get("expectedVersion")),code(m.get("fromStage"),true),outcome(m.get("outcome")),code(m.get("lossReason"),false)));}
    static Close close(Close c){if(c==null||c.outcome()==null||c.outcome()==Outcome.OPEN)throw bad();version(c.expectedVersion());String reason=code(c.lossReason(),c.outcome()==Outcome.LOST);if(c.outcome()==Outcome.WON&&reason!=null)throw bad();return new Close(c.expectedVersion(),code(c.fromStage(),true),c.outcome(),reason);}
    static int limit(String s){if(s==null)return 50;try{if(!s.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(s);if(n<1||n>100)throw bad();return n;}catch(NumberFormatException e){throw bad();}}
    static void page(int limit,String cursor){if(limit<1||limit>100||(cursor!=null&&cursor.length()>128))throw bad();}
    static Filter filter(Map<String,String> m){keys(m,Set.of("q","stage","outcome","limit","cursor"));return filter(new Filter(m.get("q"),m.get("stage"),m.containsKey("outcome")?outcome(m.get("outcome")):null,limit(m.get("limit")),m.get("cursor")));}
    static Filter filter(Filter f){if(f==null)throw bad();page(f.limit(),f.cursor());String q=text(f.q(),100,false);return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),code(f.stage(),false),f.outcome(),f.limit(),f.cursor());}
}

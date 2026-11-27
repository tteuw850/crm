package com.atlantic.crm.campaign;
import java.time.*;
import java.util.*;
import static com.atlantic.crm.campaign.CampaignModel.*;
import static com.atlantic.crm.campaign.CampaignErrors.*;
final class CampaignInput {
    private CampaignInput(){}
    private static final Set<String> DATA=Set.of("name","channel","status","startsOn","endsOn");
    static void keys(Map<String,?> m,Set<String> allowed){if(m==null||!allowed.containsAll(m.keySet()))throw bad();}
    private static Set<String> plus(String extra){var s=new HashSet<>(DATA);s.add(extra);return s;}
    static String text(Object v,int max,boolean required){
        if(v==null&&!required)return null;if(!(v instanceof String raw))throw bad();String s=raw.strip();
        if(s.isEmpty()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw bad();return s;
    }
    static String code(Object v,boolean required){String s=text(v,64,required);if(s!=null&&!s.matches("[A-Za-z0-9_-]{1,64}"))throw bad();return s;}
    static LocalDate date(Object v,boolean required){
        if(v==null&&!required)return null;String s=v instanceof LocalDate d?d.toString():text(v,10,true);
        if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw bad();
        try{LocalDate d=LocalDate.parse(s);if(d.getYear()<1)throw bad();return d;}catch(java.time.format.DateTimeParseException e){throw bad();}
    }
    static UUID uuid(Object v,boolean required){
        if(v==null&&!required)return null;if(v instanceof UUID u)return u;
        if(!(v instanceof String s))throw bad();try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}catch(IllegalArgumentException e){throw bad();}
    }
    static long version(Object v){if(!(v instanceof Integer||v instanceof Long||v instanceof Short||v instanceof Byte))throw bad();long n=((Number)v).longValue();if(n<0)throw bad();return n;}
    static String key(String k){if(k==null||!k.matches("[!-~]{1,128}"))throw bad();return k;}
    static Data data(Data d){
        if(d==null)throw bad();Data n=new Data(text(d.name(),120,true),code(d.channel(),true),code(d.status(),true),date(d.startsOn(),true),date(d.endsOn(),true));
        if(n.endsOn().isBefore(n.startsOn()))throw bad();return n;
    }
    static Data data(Map<String,?> m){return data(new Data(text(m.get("name"),120,true),code(m.get("channel"),true),code(m.get("status"),true),date(m.get("startsOn"),true),date(m.get("endsOn"),true)));}
    static Create create(Map<String,?> m){keys(m,plus("assigneeId"));return new Create(data(m),uuid(m.get("assigneeId"),false));}
    static Create create(Create c){if(c==null)throw bad();return new Create(data(c.data()),c.assigneeId());}
    static Patch patch(Map<String,?> m){keys(m,plus("expectedVersion"));return patch(new Patch(version(m.get("expectedVersion")),data(m)));}
    static Patch patch(Patch p){if(p==null||p.expectedVersion()<0)throw bad();return new Patch(p.expectedVersion(),data(p.data()));}
    static Link link(Map<String,?> m){keys(m,Set.of("expectedVersion","origin"));return link(new Link(version(m.get("expectedVersion")),text(m.get("origin"),120,true)));}
    static Link link(Link l){if(l==null||l.expectedVersion()<0)throw bad();return new Link(l.expectedVersion(),text(l.origin(),120,true));}
    static int limit(String s){if(s==null)return 50;try{if(!s.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(s);if(n<1||n>100)throw bad();return n;}catch(NumberFormatException e){throw bad();}}
    static void page(int limit,String token){if(limit<1||limit>100||(token!=null&&token.length()>128))throw bad();}
    static Filter filter(Map<String,String> m){keys(m,Set.of("q","channel","status","activeOn","limit","cursor"));return filter(new Filter(m.get("q"),m.get("channel"),m.get("status"),date(m.get("activeOn"),false),limit(m.get("limit")),m.get("cursor")));}
    static Filter filter(Filter f){if(f==null)throw bad();page(f.limit(),f.cursor());String q=text(f.q(),100,false);return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),code(f.channel(),false),code(f.status(),false),date(f.activeOn(),false),f.limit(),f.cursor());}
}

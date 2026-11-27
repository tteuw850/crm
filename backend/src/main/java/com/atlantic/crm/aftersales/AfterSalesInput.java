package com.atlantic.crm.aftersales;
import java.util.*;
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
import static com.atlantic.crm.aftersales.AfterSalesErrors.*;
final class AfterSalesInput {
    private AfterSalesInput(){}
    static void keys(Map<String,?> m,Set<String> fields){if(m==null||!fields.containsAll(m.keySet()))throw bad();}
    static void exact(Map<String,?> m,Set<String> fields){if(m==null||!m.keySet().equals(fields))throw bad();}
    static String text(Object v,int max,boolean required){
        if(v==null&&!required)return null;if(!(v instanceof String raw))throw bad();
        String s=raw.strip();if(s.isEmpty()||s.length()>max||raw.codePoints().anyMatch(Character::isISOControl))throw bad();return s;
    }
    static UUID uuid(Object v,boolean required){
        if(v==null&&!required)return null;if(v instanceof UUID u)return u;if(!(v instanceof String s))throw bad();
        try{UUID u=UUID.fromString(s);if(!u.toString().equalsIgnoreCase(s))throw bad();return u;}catch(IllegalArgumentException e){throw bad();}
    }
    static long version(Object v){if(!(v instanceof Integer||v instanceof Long||v instanceof Short||v instanceof Byte))throw bad();long n=((Number)v).longValue();if(n<0)throw bad();return n;}
    static State state(Object v){if(v instanceof State s)return s;if(!(v instanceof String s))throw bad();try{return State.valueOf(s);}catch(IllegalArgumentException e){throw bad();}}
    static String key(String k){if(k==null||!k.matches("[!-~]{1,128}"))throw bad();return k;}
    static Create create(Map<String,?> m){keys(m,Set.of("saleId","customerId","ownerId","responsibleId","orderReference","title"));return create(new Create(uuid(m.get("saleId"),true),uuid(m.get("customerId"),true),uuid(m.get("ownerId"),false),uuid(m.get("responsibleId"),false),text(m.get("orderReference"),120,false),text(m.get("title"),120,true)));}
    static Create create(Create c){if(c==null)throw bad();return new Create(uuid(c.saleId(),true),uuid(c.customerId(),true),c.ownerId(),c.responsibleId(),text(c.orderReference(),120,false),text(c.title(),120,true));}
    static Patch patch(Map<String,?> m){exact(m,Set.of("expectedVersion","title"));return patch(new Patch(version(m.get("expectedVersion")),text(m.get("title"),120,true)));}
    static Patch patch(Patch p){if(p==null||p.expectedVersion()<0)throw bad();return new Patch(p.expectedVersion(),text(p.title(),120,true));}
    static ChangeState change(Map<String,?> m){exact(m,Set.of("expectedVersion","fromState","toState"));return change(new ChangeState(version(m.get("expectedVersion")),state(m.get("fromState")),state(m.get("toState"))));}
    static ChangeState change(ChangeState c){if(c==null||c.expectedVersion()<0||c.fromState()==null||c.toState()==null||c.fromState()==c.toState())throw bad();return c;}
    static Assign assign(Map<String,?> m){exact(m,Set.of("expectedVersion","responsibleId"));return assign(new Assign(version(m.get("expectedVersion")),uuid(m.get("responsibleId"),true)));}
    static Assign assign(Assign a){if(a==null||a.expectedVersion()<0||a.responsibleId()==null)throw bad();return a;}
    static Track track(Map<String,?> m){exact(m,Set.of("expectedVersion","carrier","trackingCode","trackingStatus"));return track(new Track(version(m.get("expectedVersion")),new Tracking(text(m.get("carrier"),120,false),text(m.get("trackingCode"),120,false),trackingStatus(m.get("trackingStatus")))));}
    static String trackingStatus(Object v){String s=text(v,64,false);if(s!=null&&!s.matches("[A-Za-z0-9_-]{1,64}"))throw bad();return s;}
    static Track track(Track t){if(t==null||t.expectedVersion()<0||t.tracking()==null)throw bad();var x=t.tracking();return new Track(t.expectedVersion(),new Tracking(text(x.carrier(),120,false),text(x.trackingCode(),120,false),trackingStatus(x.trackingStatus())));}
    static int limit(String s){if(s==null)return 50;try{if(!s.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(s);if(n<1||n>100)throw bad();return n;}catch(NumberFormatException e){throw bad();}}
    static void page(int limit,String cursor){if(limit<1||limit>100||(cursor!=null&&cursor.length()>128))throw bad();}
    static Filter filter(Map<String,String> m){keys(m,Set.of("q","state","responsibleId","limit","cursor"));return filter(new Filter(m.get("q"),m.containsKey("state")?state(m.get("state")):null,uuid(m.get("responsibleId"),false),limit(m.get("limit")),m.get("cursor")));}
    static Filter filter(Filter f){if(f==null)throw bad();page(f.limit(),f.cursor());String q=text(f.q(),100,false);return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),f.state(),f.responsibleId(),f.limit(),f.cursor());}
}

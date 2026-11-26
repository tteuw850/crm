package com.atlantic.crm.lead;

import java.util.*;
import static com.atlantic.crm.lead.LeadModel.*;
import static com.atlantic.crm.lead.LeadErrors.*;

final class LeadInput {
    private LeadInput(){}
    static final Set<String> FIELDS=Set.of("name","phone","email","interest","origin");
    static void keys(Map<String,?> m,Set<String> allowed){if(m==null||!allowed.containsAll(m.keySet()))throw bad();}
    static String text(Object v,int max,boolean required){
        if(v==null&&!required)return null;
        if(!(v instanceof String raw))throw bad();String s=raw.strip();
        if(s.isEmpty()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw bad();return s;
    }
    static String phone(Object v){
        String s=text(v,40,true);if(!s.matches("\\+?[0-9(). -]+"))throw bad();
        String d=s.replaceAll("[^0-9]","");
        if(!s.startsWith("+")){if(!d.matches("[1-9][0-9]{9,10}"))throw bad();d="55"+d;}
        if(!d.matches("[1-9][0-9]{7,14}")||(d.startsWith("55")&&d.length()!=12&&d.length()!=13))throw bad();return "+"+d;
    }
    static String email(Object v){String s=text(v,254,false);if(s==null)return null;s=s.toLowerCase(Locale.ROOT);
        if(s.length()>254||!s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))throw bad();return s;}
    static String classification(Object v){String s=text(v,64,false);if(s!=null&&!s.matches("[A-Za-z0-9_-]{1,64}"))throw bad();return s;}
    static long version(Object v){if(!(v instanceof Integer||v instanceof Long||v instanceof Short||v instanceof Byte))throw bad();long n=((Number)v).longValue();if(n<0)throw bad();return n;}
    static void version(long v){if(v<0)throw bad();}
    static UUID uuid(Object v){if(!(v instanceof String s))throw bad();try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}catch(IllegalArgumentException ex){throw bad();}}
    static String key(String k){if(k==null||!k.matches("[!-~]{1,128}"))throw bad();return k;}
    static State state(Object v){if(v instanceof State s)return s;if(!(v instanceof String s))throw bad();try{return State.valueOf(s);}catch(IllegalArgumentException e){throw bad();}}
    static Create create(Map<String,?> m){keys(m,FIELDS);return new Create(text(m.get("name"),120,true),phone(m.get("phone")),email(m.get("email")),text(m.get("interest"),120,false),text(m.get("origin"),120,false));}
    static Create create(Create c){if(c==null)throw bad();return new Create(text(c.name(),120,true),phone(c.phone()),email(c.email()),text(c.interest(),120,false),text(c.origin(),120,false));}
    static Patch patch(Map<String,?> m){
        Set<String> allowed=new HashSet<>(FIELDS);allowed.add("expectedVersion");keys(m,allowed);
        Map<String,Object> changes=new TreeMap<>();m.forEach((k,v)->{if(!k.equals("expectedVersion"))changes.put(k,v);});
        return patch(new Patch(version(m.get("expectedVersion")),changes));
    }
    static Patch patch(Patch p){
        if(p==null||p.changes().isEmpty())throw bad();version(p.expectedVersion());keys(p.changes(),FIELDS);
        Map<String,Object> n=new TreeMap<>();p.changes().forEach((k,v)->n.put(k,switch(k){
            case "name"->text(v,120,true);case "phone"->phone(v);case "email"->email(v);case "interest","origin"->text(v,120,false);default->throw bad();}));
        return new Patch(p.expectedVersion(),n);
    }
    static Create merge(View v,Patch p){Map<String,Object> c=p.changes();return create(new Create((String)c.getOrDefault("name",v.name()),(String)c.getOrDefault("phone",v.phone()),(String)c.getOrDefault("email",v.email()),(String)c.getOrDefault("interest",v.interest()),(String)c.getOrDefault("origin",v.origin())));}
    static Assign assign(Map<String,?> m){keys(m,Set.of("expectedVersion","assigneeId"));return new Assign(version(m.get("expectedVersion")),uuid(m.get("assigneeId")));}
    static Claim claim(Map<String,?> m){keys(m,Set.of("expectedVersion"));return new Claim(version(m.get("expectedVersion")));}
    static Classify classify(Map<String,?> m){keys(m,Set.of("expectedVersion","classification"));if(!m.containsKey("classification"))throw bad();return new Classify(version(m.get("expectedVersion")),classification(m.get("classification")));}
    static ChangeState changeState(Map<String,?> m){keys(m,Set.of("expectedVersion","state"));return new ChangeState(version(m.get("expectedVersion")),state(m.get("state")));}
    static Link link(Map<String,?> m){keys(m,Set.of("expectedVersion","customerId"));if(!m.containsKey("customerId"))throw bad();return new Link(version(m.get("expectedVersion")),m.get("customerId")==null?null:uuid(m.get("customerId")));}
    static int limit(String s){if(s==null)return 50;try{if(!s.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(s);if(n<1||n>100)throw bad();return n;}catch(NumberFormatException e){throw bad();}}
    static void page(int limit,String cursor){if(limit<1||limit>100||(cursor!=null&&cursor.length()>128))throw bad();}
    static Filter filter(Map<String,String> m){keys(m,Set.of("q","state","classification","limit","cursor"));return filter(new Filter(m.get("q"),m.containsKey("state")?state(m.get("state")):null,m.get("classification"),limit(m.get("limit")),m.get("cursor")));}
    static Filter filter(Filter f){if(f==null)throw bad();page(f.limit(),f.cursor());String q=text(f.q(),100,false);return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),f.state(),classification(f.classification()),f.limit(),f.cursor());}
    static QueueFilter queue(Map<String,String> m){keys(m,Set.of("limit","cursor"));return new QueueFilter(limit(m.get("limit")),m.get("cursor"));}
}

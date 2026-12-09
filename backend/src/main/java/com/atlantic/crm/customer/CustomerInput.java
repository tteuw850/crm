package com.atlantic.crm.customer;

import java.util.*;
import static com.atlantic.crm.customer.CustomerDtos.*;
import static com.atlantic.crm.customer.CustomerErrors.*;

final class CustomerInput {
    private static final Set<String> FIELDS=Set.of("kind","name","email","phone","document","city","uf");
    private static final Set<String> UFS=Set.of("AC","AL","AP","AM","BA","CE","DF","ES","GO","MA","MT","MS","MG","PA","PB","PR","PE","PI","RJ","RN","RS","RO","RR","SC","SP","SE","TO");
    private CustomerInput() {}
    static void keys(Map<String,?> m,Set<String> allowed) {
        if(m==null||!allowed.containsAll(m.keySet())) throw bad();
    }
    static String text(Object v,int max,boolean required) {
        if(v==null&&!required)return null;
        if(!(v instanceof String raw))throw bad();
        String s=raw.strip();
        if(s.isEmpty()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw bad();
        return s;
    }
    static Kind kind(Object v) {
        if(v instanceof Kind k)return k;
        if(!(v instanceof String s))throw bad();
        try{return Kind.valueOf(s);}catch(IllegalArgumentException e){throw bad();}
    }
    static String email(Object v) {
        String s=text(v,254,false);
        if(s==null)return null;
        s=s.toLowerCase(Locale.ROOT);
        if(s.length()>254||!s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))throw bad();
        return s;
    }
    static String phone(Object v) {
        String s=text(v,40,false);
        if(s==null)return null;
        if(!s.matches("\\+?[0-9(). -]+"))throw bad();
        boolean international=s.startsWith("+");
        String digits=s.replaceAll("[^0-9]","");
        if(!international) {
            if(!digits.matches("[1-9][0-9]{9,10}"))throw bad();
            digits="55"+digits;
        }
        if(!digits.matches("[1-9][0-9]{7,14}"))throw bad();
        if(digits.startsWith("55")&&!(digits.length()==12||digits.length()==13))throw bad();
        return "+"+digits;
    }
    static String document(Object v) {
        String s=text(v,24,false);
        if(s==null)return null;
        if(!s.matches("[0-9./ -]+"))throw bad();
        String d=s.replaceAll("[^0-9]","");
        if(d.length()!=11&&d.length()!=14)throw bad();
        if(d.chars().distinct().count()==1)throw bad();
        int[] first=d.length()==11?new int[]{10,9,8,7,6,5,4,3,2}:new int[]{5,4,3,2,9,8,7,6,5,4,3,2};
        int[] second=d.length()==11?new int[]{11,10,9,8,7,6,5,4,3,2}:new int[]{6,5,4,3,2,9,8,7,6,5,4,3,2};
        if(d.charAt(d.length()-2)-'0'!=digit(d,first)||d.charAt(d.length()-1)-'0'!=digit(d,second))throw bad();
        return d;
    }
    private static int digit(String s,int[] weights){int sum=0;for(int i=0;i<weights.length;i++)sum+=(s.charAt(i)-'0')*weights[i];int r=sum%11;return r<2?0:11-r;}
    static String uf(Object v){String s=text(v,2,false);if(s==null)return null;s=s.toUpperCase(Locale.ROOT);if(!UFS.contains(s))throw bad();return s;}
    static long version(Object v){if(!(v instanceof Integer||v instanceof Long||v instanceof Short||v instanceof Byte))throw bad();long n=((Number)v).longValue();if(n<0)throw bad();return n;}
    static UUID uuid(String s){try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}catch(IllegalArgumentException|NullPointerException ex){throw bad();}}
    static String key(String k){if(k==null||!k.matches("[!-~]{1,128}"))throw bad();return k;}
    record Destination(Create data,UUID ownerId,UUID teamId){}
    static Destination destination(Map<String,?> m){
        var fields=new HashSet<>(FIELDS);fields.addAll(Set.of("ownerId","teamId"));keys(m,fields);
        var copy=new HashMap<String,Object>(m);Object owner=copy.remove("ownerId"),team=copy.remove("teamId");
        if((owner==null)!=(team==null)||owner!=null&&(!(owner instanceof String)||!(team instanceof String)))throw bad();
        return new Destination(create(copy),owner==null?null:uuid((String)owner),team==null?null:uuid((String)team));
    }
    static Create create(Map<String,?> m){
        keys(m,FIELDS);return create(new Create(kind(m.get("kind")),text(m.get("name"),120,true),email(m.get("email")),phone(m.get("phone")),document(m.get("document")),text(m.get("city"),100,false),uf(m.get("uf"))));
    }
    static Create create(Create c){
        if(c==null)throw bad();
        Create n=new Create(kind(c.kind()),text(c.name(),120,true),email(c.email()),phone(c.phone()),document(c.document()),text(c.city(),100,false),uf(c.uf()));
        if(n.email()==null&&n.phone()==null&&n.document()==null)throw bad();
        if(n.document()!=null&&(n.kind()==Kind.PERSON?n.document().length()!=11:n.document().length()!=14))throw bad();
        return n;
    }
    static Patch patch(Map<String,?> m){
        Set<String> allowed=new HashSet<>(FIELDS);allowed.add("expectedVersion");keys(m,allowed);
        Map<String,Object> changes=new TreeMap<>();m.forEach((k,v)->{if(!k.equals("expectedVersion"))changes.put(k,v);});
        return patch(new Patch(version(m.get("expectedVersion")),changes));
    }
    static Patch patch(Patch p){
        if(p==null||p.expectedVersion()<0||p.changes().isEmpty())throw bad();keys(p.changes(),FIELDS);
        Map<String,Object> n=new TreeMap<>();
        p.changes().forEach((k,v)->n.put(k,switch(k){
            case "kind"->kind(v);case "name"->text(v,120,true);case "email"->email(v);case "phone"->phone(v);
            case "document"->document(v);case "city"->text(v,100,false);case "uf"->uf(v);default->throw bad();
        }));
        return new Patch(p.expectedVersion(),n);
    }
    static Create merge(CustomerEntity e,Patch p){
        Map<String,Object> c=p.changes();return create(new Create((Kind)c.getOrDefault("kind",e.kind),(String)c.getOrDefault("name",e.name),
            (String)c.getOrDefault("email",e.email),(String)c.getOrDefault("phone",e.phone),(String)c.getOrDefault("document",e.document),
            (String)c.getOrDefault("city",e.city),(String)c.getOrDefault("uf",e.uf)));
    }
    static Favorite favorite(Map<String,?> m){keys(m,Set.of("expectedVersion","favorite"));if(!(m.get("favorite") instanceof Boolean b))throw bad();return new Favorite(version(m.get("expectedVersion")),b);}
    static boolean bool(String v){if(v==null||v.equals("false"))return false;if(v.equals("true"))return true;throw bad();}
    static int limit(String v){if(v==null)return 50;try{if(!v.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(v);if(n<1||n>100)throw bad();return n;}catch(NumberFormatException e){throw bad();}}
    static Filter filter(Map<String,String> m){
        keys(m,Set.of("q","city","uf","kind","favoriteOnly","includeInactive","limit","cursor"));
        return filter(new Filter(m.get("q"),m.get("city"),m.get("uf"),m.containsKey("kind")?kind(m.get("kind")):null,bool(m.get("favoriteOnly")),bool(m.get("includeInactive")),limit(m.get("limit")),m.get("cursor")));
    }
    static Filter filter(Filter f){
        if(f==null||f.limit()<1||f.limit()>100||(f.cursor()!=null&&f.cursor().length()>128))throw bad();
        String q=text(f.q(),100,false),city=text(f.city(),100,false);
        return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),city==null?null:city.toLowerCase(Locale.ROOT),uf(f.uf()),f.kind(),f.favoriteOnly(),f.includeInactive(),f.limit(),f.cursor());
    }
    static List<String> changed(CustomerEntity e,Create n){
        var fields=new ArrayList<String>();
        if(e.kind!=n.kind())fields.add("kind");if(!Objects.equals(e.name,n.name()))fields.add("name");
        if(!Objects.equals(e.email,n.email()))fields.add("email");if(!Objects.equals(e.phone,n.phone()))fields.add("phone");
        if(!Objects.equals(e.document,n.document()))fields.add("document");if(!Objects.equals(e.city,n.city()))fields.add("city");
        if(!Objects.equals(e.uf,n.uf()))fields.add("uf");return List.copyOf(fields);
    }
}

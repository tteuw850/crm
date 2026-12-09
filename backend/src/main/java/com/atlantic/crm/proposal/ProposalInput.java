package com.atlantic.crm.proposal;
import java.math.*;
import java.time.*;
import java.util.*;
import static com.atlantic.crm.proposal.ProposalModel.*;
import static com.atlantic.crm.proposal.ProposalErrors.*;
final class ProposalInput {
    private ProposalInput(){}
    private static final BigDecimal MAX=new BigDecimal("9999999999999999.99");
    private static final BigDecimal ZERO=new BigDecimal("0.00");
    private static final Set<String> TERMS=Set.of("title","validUntil","items","discount","payment");
    static void keys(Map<?,?> m,Set<String> allowed){if(m==null||!allowed.containsAll(m.keySet()))throw bad();}
    static Set<String> plus(String... extra){Set<String> s=new HashSet<>(TERMS);s.addAll(List.of(extra));return s;}
    static String text(Object v,int max,boolean required){
        if(v==null&&!required)return null;if(!(v instanceof String raw))throw bad();String s=raw.strip();
        if(s.isEmpty()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw bad();return s;
    }
    static BigDecimal decimal(Object v,int digits,int scale){
        if(!(v instanceof String||v instanceof BigDecimal||v instanceof Integer||v instanceof Long||v instanceof BigInteger))throw bad();
        String s=v instanceof BigDecimal b?b.toPlainString():v.toString();
        if(!s.matches("[0-9]{1,"+digits+"}(\\.[0-9]{1,"+scale+"})?"))throw bad();
        try{return new BigDecimal(s).setScale(scale,RoundingMode.UNNECESSARY);}catch(ArithmeticException|NumberFormatException e){throw bad();}
    }
    static BigDecimal money(Object v){return decimal(v,16,2);}
    static BigDecimal quantity(Object v){BigDecimal q=decimal(v,9,3);if(q.signum()<=0)throw bad();return q;}
    static BigDecimal exact(BigDecimal v){try{BigDecimal n=v.setScale(2,RoundingMode.UNNECESSARY);if(n.signum()<0||n.compareTo(MAX)>0)throw bad();return n;}catch(ArithmeticException e){throw bad();}}
    static LocalDate date(Object v){
        if(v==null)return null;String s=v instanceof LocalDate d?d.toString():text(v,10,true);
        if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw bad();
        try{LocalDate d=LocalDate.parse(s);if(d.getYear()<1)throw bad();return d;}catch(java.time.format.DateTimeParseException e){throw bad();}
    }
    static UUID uuid(Object v,boolean required){
        if(v==null&&!required)return null;if(v instanceof UUID u)return u;if(!(v instanceof String s))throw bad();
        try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}catch(IllegalArgumentException e){throw bad();}
    }
    static long version(Object v){if(!(v instanceof Integer||v instanceof Long||v instanceof Short||v instanceof Byte))throw bad();long n=((Number)v).longValue();version(n);return n;}
    static void version(long v){if(v<0||v==Long.MAX_VALUE)throw bad();}
    static int revision(Object v){long n=version(v);if(n<1||n>Integer.MAX_VALUE)throw bad();return (int)n;}
    static int revision(String v){if(v==null||!v.matches("[1-9][0-9]{0,9}"))throw bad();try{return revision(Integer.parseInt(v));}catch(NumberFormatException e){throw bad();}}
    static String key(String k){if(k==null||!k.matches("[!-~]{1,128}"))throw bad();return k;}
    static State state(Object v){if(v instanceof State s)return s;if(!(v instanceof String s))throw bad();try{return State.valueOf(s);}catch(IllegalArgumentException e){throw bad();}}
    static Terms terms(Map<String,?> m){
        if(!(m.get("items") instanceof List<?> lines)||lines.isEmpty()||lines.size()>100)throw bad();
        List<LineInput> items=new ArrayList<>();
        for(Object o:lines){if(!(o instanceof Map<?,?> line))throw bad();keys(line,Set.of("description","quantity","unitValue"));
            items.add(new LineInput(text(line.get("description"),240,true),quantity(line.get("quantity")),money(line.get("unitValue"))));}
        return normalize(new Terms(text(m.get("title"),120,true),date(m.get("validUntil")),items,m.get("discount")==null?ZERO:money(m.get("discount")),payment(m.get("payment"))));
    }
    static Terms normalize(Terms t){
        if(t==null||t.items()==null||t.items().isEmpty()||t.items().size()>100)throw bad();
        List<LineInput> items=new ArrayList<>();
        for(LineInput i:t.items()){if(i==null)throw bad();items.add(new LineInput(text(i.description(),240,true),quantity(i.quantity()),money(i.unitValue())));}
        return new Terms(text(t.title(),120,true),date(t.validUntil()),items,t.discount()==null?ZERO:money(t.discount()),payment(t.payment()));
    }
    static Calculated calculate(Terms input){
        Terms t=normalize(input);List<Item> items=new ArrayList<>();BigDecimal subtotal=ZERO;
        for(LineInput i:t.items()){BigDecimal sub=exact(i.quantity().multiply(i.unitValue()));subtotal=exact(subtotal.add(sub));items.add(new Item(i.description(),i.quantity(),i.unitValue(),sub));}
        if(t.discount().compareTo(subtotal)>0)throw bad();
        return new Calculated(t.title(),t.validUntil(),items,subtotal,t.discount(),exact(subtotal.subtract(t.discount())),t.payment());
    }
    static Payment payment(Object value){
        if(value==null)return null;
        Payment p;
        if(value instanceof Payment x)p=x;
        else if(value instanceof Map<?,?> m){
            keys(m,Set.of("kind","installments","details"));
            PaymentKind kind;try{kind=PaymentKind.valueOf(text(m.get("kind"),20,true));}catch(IllegalArgumentException e){throw bad();}
            Integer count=null;if(m.get("installments")!=null){long n=version(m.get("installments"));if(n<2||n>Integer.MAX_VALUE)throw bad();count=(int)n;}
            p=new Payment(kind,count,text(m.get("details"),240,false));
        }else throw bad();
        if(p.kind()==null)throw bad();String detail=text(p.details(),240,false);
        switch(p.kind()){
            case CASH -> {if(p.installments()!=null||detail!=null)throw bad();}
            case INSTALLMENTS -> {if(p.installments()==null||p.installments()<2||detail!=null)throw bad();}
            case CUSTOM -> {if(p.installments()!=null||detail==null)throw bad();}
        }
        return new Payment(p.kind(),p.installments(),detail);
    }
    static Send send(Map<String,?> m){
        keys(m,Set.of("expectedVersion","expectedRevision","conversationId","episodeId","previousSendId","intentionalResend"));
        return send(new Send(version(m.get("expectedVersion")),revision(m.get("expectedRevision")),uuid(m.get("conversationId"),true),uuid(m.get("episodeId"),true),uuid(m.get("previousSendId"),false),synthetic(m.get("intentionalResend"))));
    }
    static Send send(Send s){if(s==null||s.conversationId()==null||s.episodeId()==null||s.intentionalResend()!=(s.previousSendId()!=null))throw bad();version(s.expectedVersion());revision(s.expectedRevision());return s;}
    static Simulate simulate(Map<String,?> m){keys(m,Set.of("expectedVersion","expectedRevision"));return new Simulate(version(m.get("expectedVersion")),revision(m.get("expectedRevision")));}
    static Create create(Map<String,?> m){keys(m,plus("assigneeId","customerId","opportunityId"));return new Create(terms(m),uuid(m.get("assigneeId"),false),uuid(m.get("customerId"),false),uuid(m.get("opportunityId"),false));}
    static Create create(Create c){if(c==null)throw bad();return new Create(normalize(c.terms()),c.assigneeId(),c.customerId(),c.opportunityId());}
    static Revise revise(Map<String,?> m){keys(m,plus("expectedVersion","expectedRevision","fromState"));return revise(new Revise(version(m.get("expectedVersion")),revision(m.get("expectedRevision")),state(m.get("fromState")),terms(m)));}
    static Revise revise(Revise r){if(r==null||r.fromState()==null)throw bad();version(r.expectedVersion());revision(r.expectedRevision());if(r.expectedRevision()==Integer.MAX_VALUE)throw bad();return new Revise(r.expectedVersion(),r.expectedRevision(),r.fromState(),normalize(r.terms()));}
    static ChangeState change(Map<String,?> m){keys(m,Set.of("expectedVersion","expectedRevision","fromState","toState","evidence","synthetic"));return change(new ChangeState(version(m.get("expectedVersion")),revision(m.get("expectedRevision")),state(m.get("fromState")),state(m.get("toState")),text(m.get("evidence"),500,false),synthetic(m.get("synthetic"))));}
    static ChangeState change(ChangeState c){if(c==null||c.fromState()==null||c.toState()==null||c.fromState()==c.toState()||c.toState()==State.ACCEPTED||c.toState()==State.DRAFT)throw bad();version(c.expectedVersion());revision(c.expectedRevision());return new ChangeState(c.expectedVersion(),c.expectedRevision(),c.fromState(),c.toState(),text(c.evidence(),500,false),c.synthetic());}
    static Accept accept(Map<String,?> m){keys(m,Set.of("expectedVersion","expectedRevision","confirmationEvidence","synthetic"));return accept(new Accept(version(m.get("expectedVersion")),revision(m.get("expectedRevision")),text(m.get("confirmationEvidence"),500,false),synthetic(m.get("synthetic"))));}
    static Accept accept(Accept a){if(a==null)throw bad();version(a.expectedVersion());revision(a.expectedRevision());return new Accept(a.expectedVersion(),a.expectedRevision(),text(a.confirmationEvidence(),500,false),a.synthetic());}
    static boolean synthetic(Object v){if(v==null)return false;if(v instanceof Boolean b)return b;throw bad();}
    static int limit(String s){if(s==null)return 50;try{if(!s.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(s);page(n,null);return n;}catch(NumberFormatException e){throw bad();}}
    static void page(int limit,String cursor){if(limit<1||limit>100||(cursor!=null&&cursor.length()>128))throw bad();}
    static Filter filter(Map<String,String> m){keys(m,Set.of("q","state","assigneeId","limit","cursor"));return filter(new Filter(m.get("q"),m.containsKey("state")?state(m.get("state")):null,uuid(m.get("assigneeId"),false),limit(m.get("limit")),m.get("cursor")));}
    static Filter filter(Filter f){if(f==null)throw bad();page(f.limit(),f.cursor());String q=text(f.q(),100,false);return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),f.state(),f.assigneeId(),f.limit(),f.cursor());}
}

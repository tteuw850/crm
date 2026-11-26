package com.atlantic.crm.identity;

import java.util.*;
import static com.atlantic.crm.identity.IdentityDtos.*;

final class IdentityInput {
    private IdentityInput() {}
    static String name(String s) { if(s==null||s.isBlank()||s.strip().length()>120) throw IdentityException.bad(); return s.strip(); }
    static String email(String s) {
        if(s==null) throw IdentityException.bad(); s=s.strip().toLowerCase(Locale.ROOT);
        if(s.length()>254||!s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw IdentityException.bad(); return s;
    }
    static void version(long v) { if(v<0) throw IdentityException.bad(); }
    static void limit(int n) { if(n<1||n>100) throw IdentityException.bad(); }
    static List<UUID> ids(List<UUID> ids) {
        if(ids==null||ids.size()>100||ids.stream().anyMatch(Objects::isNull)||new HashSet<>(ids).size()!=ids.size()) throw IdentityException.bad();
        return ids.stream().sorted(Comparator.comparing(UUID::toString)).toList();
    }
    static UUID uuid(String s) {
        try { UUID id=UUID.fromString(s); if(!id.toString().equalsIgnoreCase(s)) throw IdentityException.bad(); return id; }
        catch(IllegalArgumentException|NullPointerException e) { throw IdentityException.bad(); }
    }
    static void keys(Map<String,?> m,String... allowed) {
        if(m==null||!Set.of(allowed).containsAll(m.keySet())||m.values().stream().anyMatch(Objects::isNull)) throw IdentityException.bad();
    }
    static String text(Map<String,?> m,String k,boolean required) {
        Object v=m.get(k); if(v==null&&!required) return null; if(!(v instanceof String s)) throw IdentityException.bad(); return s;
    }
    static long expected(Map<String,?> m) {
        Object v=m.get("expectedVersion");
        if(!(v instanceof Number)) throw IdentityException.bad();
        try { long n=Long.parseLong(v.toString()); version(n); return n; } catch(NumberFormatException e) { throw IdentityException.bad(); }
    }
    static Boolean bool(Map<String,?> m,String k) {
        if(!m.containsKey(k)) return null; if(!(m.get(k) instanceof Boolean b)) throw IdentityException.bad(); return b;
    }
    static <E extends Enum<E>> E en(Map<String,?> m,String k,Class<E> type,boolean required) {
        String s=text(m,k,required); if(s==null) return null;
        try { return Enum.valueOf(type,s); } catch(IllegalArgumentException e) { throw IdentityException.bad(); }
    }
    static List<UUID> list(Map<String,?> m,String k) {
        if(!(m.get(k) instanceof List<?> xs)) throw IdentityException.bad();
        List<UUID> out=new ArrayList<>(); for(Object x:xs) { if(!(x instanceof String s)) throw IdentityException.bad(); out.add(uuid(s)); } return ids(out);
    }
    static int pageLimit(Map<String,String> m) {
        try { int n=Integer.parseInt(m.getOrDefault("limit","50")); limit(n); return n; } catch(NumberFormatException e) { throw IdentityException.bad(); }
    }
    static String key(String s) { if(s==null||!s.matches("[!-~]{1,128}")) throw IdentityException.bad(); return s; }
}

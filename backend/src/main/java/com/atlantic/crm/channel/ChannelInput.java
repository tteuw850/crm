package com.atlantic.crm.channel;
import com.atlantic.crm.identity.IdentityException;
import java.util.*;
import static com.atlantic.crm.channel.ChannelModel.*;
final class ChannelInput {
    private ChannelInput() {}
    static IdentityException bad() { return new IdentityException(400, "INVALID_INPUT"); }
    static UUID uuid(Object v) {
        if (!(v instanceof String s) || !s.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")) throw bad();
        try { return UUID.fromString(s); } catch (IllegalArgumentException e) { throw bad(); }
    }
    static String label(String s) {
        if (s == null || s.isBlank() || s.strip().length() > 120 || s.chars().anyMatch(Character::isISOControl)) throw bad();
        return s.strip();
    }
    static List<UUID> teams(List<UUID> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 100 || ids.stream().anyMatch(Objects::isNull)
            || new HashSet<>(ids).size() != ids.size()) throw bad();
        return ids.stream().sorted(Comparator.comparing(UUID::toString)).toList();
    }
    static Create create(Create c) {
        if (c == null || c.kind() == null || (c.kind() == Kind.WHATSAPP_PERSONAL) != (c.ownerUserId() != null)) throw bad();
        return new Create(c.kind(), label(c.label()), teams(c.teamIds()), c.ownerUserId());
    }
    static Patch patch(Patch p) {
        if (p == null || p.expectedVersion() < 0 || (p.label() == null && p.teamIds() == null && p.state() == null)) throw bad();
        return new Patch(p.expectedVersion(), p.label() == null ? null : label(p.label()),
            p.teamIds() == null ? null : teams(p.teamIds()), p.state());
    }
    static String key(String k) {
        if (k == null || !k.matches("[!-~]{1,128}")) throw bad();
        return k;
    }
    static int limit(int v) { if(v < 1 || v > 100) throw bad(); return v; }
    static void keys(Map<?,?> m, String... allowed) {
        if(m == null || !Set.of(allowed).containsAll(m.keySet()) || m.values().stream().anyMatch(Objects::isNull)) throw bad();
    }
    static String text(Map<?,?> m,String k,boolean required) {
        Object v=m.get(k); if(v==null&&!required)return null;
        if(!(v instanceof String s))throw bad(); return s;
    }
    static <E extends Enum<E>> E en(Map<?,?> m,String k,Class<E> type,boolean required) {
        String s=text(m,k,required); if(s==null)return null;
        try{return Enum.valueOf(type,s);}catch(IllegalArgumentException e){throw bad();}
    }
    static List<UUID> teamList(Map<?,?> m,boolean required) {
        Object v=m.get("teamIds"); if(v==null&&!required)return null;
        if(!(v instanceof List<?> l))throw bad(); return teams(l.stream().map(ChannelInput::uuid).toList());
    }
    static long expected(Map<?,?> m) {
        Object v=m.get("expectedVersion");
        if(!(v instanceof Integer || v instanceof Long))throw bad();
        long n=((Number)v).longValue(); if(n<0)throw bad(); return n;
    }
}

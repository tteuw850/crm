package com.atlantic.crm.conversation;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;
import static com.atlantic.crm.conversation.ConversationModel.*;
final class ConversationInput {
    static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
    static UUID uuid(Object v){
        if(!(v instanceof String s)||!s.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}"))throw bad();
        return UUID.fromString(s);
    }
    static void keys(Map<?,?> m,String... allowed){
        if(m==null||!Set.of(allowed).containsAll(m.keySet())||m.values().stream().anyMatch(Objects::isNull))throw bad();
    }
    static String text(Map<?,?> m,String k,boolean required){
        Object v=m.get(k);if(v==null&&!required)return null;if(!(v instanceof String s))throw bad();return s;
    }
    static UUID optional(Map<?,?> m,String k){return m.containsKey(k)?uuid(m.get(k)):null;}
    static long version(Map<?,?> m){
        Object v=m.get("expectedVersion");if(!(v instanceof Integer||v instanceof Long))throw bad();
        long n=((Number)v).longValue();if(n<0)throw bad();return n;
    }
    static String key(String key){if(key==null||!key.matches("[!-~]{1,128}"))throw bad();return key;}
    static Change change(Action a,Change c){
        if(c==null||c.expectedVersion()<0)throw bad();
        if(a==Action.CLAIM){
            if(c.reason()!=null||c.targetTeamId()!=null||c.targetAssigneeId()!=null)throw bad();return c;
        }
        if(c.reason()==null||c.reason().isBlank()||c.reason().strip().length()>500||
            c.reason().chars().anyMatch(Character::isISOControl))throw bad();
        if(a==Action.TRANSFER&&c.targetTeamId()==null)throw bad();
        if(a!=Action.TRANSFER&&(c.targetTeamId()!=null||c.targetAssigneeId()!=null))throw bad();
        return new Change(c.expectedVersion(),c.targetTeamId(),c.targetAssigneeId(),c.reason().strip());
    }
    static Filter filter(Filter f){
        if(f==null||f.limit()<1||f.limit()>100||f.q()!=null&&(f.q().isBlank()||f.q().length()>100))throw bad();
        if(f.q()!=null&&f.q().chars().anyMatch(Character::isISOControl))throw bad();
        return f;
    }
}

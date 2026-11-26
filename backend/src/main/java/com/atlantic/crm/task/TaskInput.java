package com.atlantic.crm.task;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.*;
import static com.atlantic.crm.task.TaskModel.*;

final class TaskInput {
    private TaskInput(){}
    private static final Set<String> FIELDS=Set.of("title","description","assigneeId","priority","dueAt","customerId");
    static void keys(Map<String,?> m,Set<String> allowed){if(m==null||!allowed.containsAll(m.keySet()))throw bad();}
    static String string(Object value){if(!(value instanceof String s))throw bad();return s;}
    static String optional(Object value){return value==null?null:string(value);}
    static UUID uuid(Object value){
        try{String s=string(value);UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}
        catch(IllegalArgumentException e){throw bad();}
    }
    static UUID optionalId(Object value){return value==null?null:uuid(value);}
    static <E extends Enum<E>> E code(Object value,Class<E> type){
        try{return Enum.valueOf(type,string(value));}catch(IllegalArgumentException e){throw bad();}
    }
    static Instant instant(Object value){try{return Instant.parse(string(value));}catch(DateTimeParseException e){throw bad();}}
    static long version(Object value){
        if(!(value instanceof Integer||value instanceof Long||value instanceof Short||value instanceof Byte))throw bad();
        long n=((Number)value).longValue();TaskModel.version(n);return n;
    }
    static int limit(String value){
        if(value==null)return 50;
        try{if(!value.matches("[0-9]{1,3}"))throw bad();int n=Integer.parseInt(value);if(n<1||n>100)throw bad();return n;}
        catch(NumberFormatException e){throw bad();}
    }
    static Boolean bool(String value){if(value==null)return null;if(value.equals("true"))return true;if(value.equals("false"))return false;throw bad();}
    static Draft create(Map<String,?> m){
        keys(m,FIELDS);return validate(new Draft(string(m.get("title")),optional(m.get("description")),uuid(m.get("assigneeId")),
            code(m.get("priority"),Priority.class),instant(m.get("dueAt")),optionalId(m.get("customerId"))));
    }
    static Update update(Map<String,?> m){
        Set<String> allowed=new HashSet<>(FIELDS);allowed.add("expectedVersion");keys(m,allowed);
        Map<String,Object> fields=new HashMap<>(m);fields.remove("expectedVersion");
        // Full replacement: optional fields must be explicitly present to clear them.
        if(!fields.containsKey("description")||!fields.containsKey("customerId"))throw bad();
        return new Update(version(m.get("expectedVersion")),create(fields));
    }
    static Transition transition(Map<String,?> m){keys(m,Set.of("expectedVersion"));return new Transition(version(m.get("expectedVersion")));}
    static Filter filter(Map<String,String> q){
        keys(q,Set.of("q","status","assigneeId","priority","overdue","limit","cursor"));
        return validate(new Filter(q.get("q"),q.containsKey("status")?code(q.get("status"),Status.class):null,
            optionalId(q.get("assigneeId")),q.containsKey("priority")?code(q.get("priority"),Priority.class):null,
            bool(q.get("overdue")),limit(q.get("limit")),q.get("cursor")));
    }
}

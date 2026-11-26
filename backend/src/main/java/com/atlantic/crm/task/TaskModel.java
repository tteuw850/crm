package com.atlantic.crm.task;

import com.atlantic.crm.identity.IdentityException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

public final class TaskModel {
    private TaskModel() {}
    public enum Priority { NORMAL, URGENT }
    // OPEN is a candidate normalized state; overdue is derived, never persisted.
    public enum Status { OPEN, COMPLETED, CANCELLED }
    public enum Operation { READ, CREATE, UPDATE, COMPLETE, CANCEL, HISTORY, ASSIGN, LINK_CUSTOMER }
    public enum Scope { OWN, TEAM, GLOBAL }
    public record Draft(String title,String description,UUID assigneeId,Priority priority,Instant dueAt,UUID customerId) {}
    public record Update(long expectedVersion,Draft draft) {}
    public record Transition(long expectedVersion) {}
    public record Filter(String q,Status status,UUID assigneeId,Priority priority,Boolean overdue,int limit,String cursor) {}
    public record View(UUID id,String title,String description,UUID assigneeId,UUID teamId,Priority priority,
        Instant dueAt,Status status,boolean overdue,UUID customerId,long version,Instant createdAt,Instant updatedAt) {}
    public record Mutation(UUID id,long version) {}
    public record History(UUID id,long version,List<String> changedFields,UUID actorId,Instant occurredAt,String action) {}
    public record Page<T>(List<T> items,String nextCursor) { public Page { items=List.copyOf(items); } }
    public static boolean overdue(Status status,Instant dueAt,Instant now) {
        return status==Status.OPEN && dueAt.isBefore(now);
    }
    static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
    static IdentityException unauthorized(){return new IdentityException(401,"SESSION_REQUIRED");}
    static IdentityException forbidden(){return new IdentityException(403,"FORBIDDEN");}
    static IdentityException missing(){return new IdentityException(404,"NOT_FOUND");}
    static IdentityException conflict(String code){return new IdentityException(409,code);}
    static IdentityException unavailable(){return new IdentityException(503,"TASK_DEPENDENCY_UNAVAILABLE");}
    static String text(String raw,int max,boolean required){
        if(raw==null&&!required)return null;
        if(raw==null)throw bad();
        String value=raw.strip();
        if(value.isEmpty()||value.length()>max||value.codePoints().anyMatch(c->Character.isISOControl(c)&&c!=10&&c!=13&&c!=9))throw bad();
        return value;
    }
    static Draft validate(Draft d){
        if(d==null||d.assigneeId()==null||d.priority()==null||d.dueAt()==null)throw bad();
        String title=text(d.title(),120,true);
        if(title.codePoints().anyMatch(Character::isISOControl))throw bad();
        // PostgreSQL timestamptz stores microseconds. Reject out-of-range dates.
        Instant due=d.dueAt().truncatedTo(ChronoUnit.MICROS);
        if(due.isBefore(Instant.parse("0001-01-01T00:00:00Z"))||!due.isBefore(Instant.parse("9999-01-01T00:00:00Z")))throw bad();
        return new Draft(title,text(d.description(),4000,false),d.assigneeId(),d.priority(),due,d.customerId());
    }
    static Filter validate(Filter f){
        if(f==null||f.limit()<1||f.limit()>100||(f.cursor()!=null&&f.cursor().length()>128))throw bad();
        if(Boolean.TRUE.equals(f.overdue())&&f.status()!=null&&f.status()!=Status.OPEN)throw bad();
        String q=text(f.q(),100,false);
        return new Filter(q==null?null:q.toLowerCase(Locale.ROOT),f.status(),f.assigneeId(),f.priority(),f.overdue(),f.limit(),f.cursor());
    }
    static String key(String key){if(key==null||!key.matches("[!-~]{1,128}"))throw bad();return key;}
    static void version(long version){if(version<0)throw bad();}
    static void transition(Status current,Status next){
        if(current!=Status.OPEN||next==null||next==Status.OPEN)throw conflict("INVALID_TASK_TRANSITION");
    }
}

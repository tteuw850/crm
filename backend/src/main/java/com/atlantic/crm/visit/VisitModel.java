package com.atlantic.crm.visit;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;
public final class VisitModel {
    private VisitModel(){}
    public enum State { SCHEDULED, COMPLETED, CANCELLED, NO_SHOW }
    public record Draft(UUID customerId,UUID assigneeId,Instant startsAt,int durationMinutes,String notes){}
    public record Update(long expectedVersion,Draft draft){}
    public record Change(long expectedVersion,State state){}
    public record Filter(Instant from,Instant until,State state,int limit,String cursor){}
    public record View(UUID id,UUID customerId,String customerName,UUID assigneeId,UUID teamId,Instant startsAt,int durationMinutes,String notes,State state,long version,Instant createdAt,Instant updatedAt){}
    public record History(UUID id,long version,String action,Instant oldStart,Instant newStart,Integer oldDuration,int newDuration,State oldState,State newState,UUID actorId,Instant occurredAt){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
    public record Mutation(UUID id,long version){}
    static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
    static IdentityException deny(){return new IdentityException(403,"FORBIDDEN");}
    static IdentityException missing(){return new IdentityException(404,"NOT_FOUND");}
    static IdentityException conflict(String c){return new IdentityException(409,c);}
    static IdentityException unavailable(){return new IdentityException(503,"VISIT_DEPENDENCY_UNAVAILABLE");}
    static Instant instant(Instant v){
        if(v==null||v.isBefore(Instant.parse("2000-01-01T00:00:00Z"))||!v.isBefore(Instant.parse("2100-01-01T00:00:00Z")))throw bad();
        return v.truncatedTo(ChronoUnit.MICROS);
    }
    static Draft validate(Draft d){
        if(d==null||d.customerId()==null||d.assigneeId()==null||d.durationMinutes()<1||d.durationMinutes()>1440)throw bad();
        String n=d.notes()==null?null:d.notes().strip();
        if(n!=null&&(n.length()>4000||n.codePoints().anyMatch(c->Character.isISOControl(c)&&c!=10&&c!=13&&c!=9)))throw bad();
        Instant start=instant(d.startsAt());instant(start.plusSeconds(d.durationMinutes()*60L));
        return new Draft(d.customerId(),d.assigneeId(),start,d.durationMinutes(),n==null||n.isEmpty()?null:n);
    }
    static Filter validate(Filter f){
        if(f==null||f.limit()<1||f.limit()>100||(f.cursor()!=null&&f.cursor().length()>128))throw bad();
        Instant from=f.from()==null?null:instant(f.from()),until=f.until()==null?null:instant(f.until());
        if((from==null)!=(until==null)||from!=null&&(!until.isAfter(from)||Duration.between(from,until).compareTo(Duration.ofDays(62))>0))throw bad();
        return new Filter(from,until,f.state(),f.limit(),f.cursor());
    }
    static void version(long v){if(v<0)throw bad();}
    static void transition(State old,State next){if(old!=State.SCHEDULED||next==null||next==State.SCHEDULED)throw conflict("VISIT_TERMINAL");}
}


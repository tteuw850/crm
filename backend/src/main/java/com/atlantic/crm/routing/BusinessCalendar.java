package com.atlantic.crm.routing;

import java.time.*;
import java.util.Objects;
import java.util.Set;

/**
 * Approved A216 business-time calculation only. The holiday calendar is a
 * trusted immutable snapshot; persistence and update policy are not inferred.
 * It does not create, expire, reassign or escalate any attempt.
 */
public final class BusinessCalendar {
    public static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
    public static final Duration ATTEMPT_BUDGET=Duration.ofMinutes(5);
    private static final LocalTime OPEN=LocalTime.of(8,0), CLOSE=LocalTime.of(18,0);
    private final Set<LocalDate> holidays;

    public BusinessCalendar(Set<LocalDate> holidays){
        this.holidays=Set.copyOf(Objects.requireNonNull(holidays));
    }
    private boolean businessDay(LocalDate date){
        return date.getDayOfWeek()!=DayOfWeek.SATURDAY &&
               date.getDayOfWeek()!=DayOfWeek.SUNDAY && !holidays.contains(date);
    }
    private Instant opening(LocalDate date){return date.atTime(OPEN).atZone(ZONE).toInstant();}
    private Instant closing(LocalDate date){return date.atTime(CLOSE).atZone(ZONE).toInstant();}

    public boolean isOpen(Instant instant){
        var local=Objects.requireNonNull(instant).atZone(ZONE);
        return businessDay(local.toLocalDate()) &&
               !local.toLocalTime().isBefore(OPEN) && local.toLocalTime().isBefore(CLOSE);
    }

    /** Returns the same instant when open, or the next opening. */
    public Instant nextOpen(Instant instant){
        if(isOpen(instant))return instant;
        var local=instant.atZone(ZONE);
        var date=local.toLocalDate();
        if(!businessDay(date)||!local.toLocalTime().isBefore(CLOSE))
            date=date.plusDays(1);
        while(!businessDay(date))date=date.plusDays(1);
        return opening(date);
    }

    public Set<LocalDate> holidays(){return holidays;}
    /** Compute the remaining budget from a checkpoint, without retroactive calendar edits. */
    public Duration remainingFrom(Instant checkpoint,Instant observed,Duration budget){
        if(observed.isBefore(checkpoint)||budget.isNegative()||budget.compareTo(ATTEMPT_BUDGET)>0)throw new IllegalArgumentException("INVALID_CLOCK");
        var cursor=nextOpen(checkpoint);var remaining=budget;
        while(cursor.isBefore(observed)&&!remaining.isZero()){
            var close=closing(cursor.atZone(ZONE).toLocalDate());
            var until=observed.isBefore(close)?observed:close;
            var used=Duration.between(cursor,until);
            if(used.compareTo(remaining)>=0)return Duration.ZERO;
            remaining=remaining.minus(used);cursor=nextOpen(close);
        }
        return remaining;
    }
    public Instant deadlineFrom(Instant checkpoint,Duration budget){
        if(budget.isNegative()||budget.compareTo(ATTEMPT_BUDGET)>0)throw new IllegalArgumentException("INVALID_CLOCK");
        if(budget.isZero())return checkpoint;
        var cursor=nextOpen(checkpoint);var remaining=budget;
        while(true){
            var close=closing(cursor.atZone(ZONE).toLocalDate());var available=Duration.between(cursor,close);
            if(remaining.compareTo(available)<=0)return cursor.plus(remaining);
            remaining=remaining.minus(available);cursor=nextOpen(close);
        }
    }
    /** An effective assignment may only begin while open. */
    public Instant deadline(Instant assignedAt){
        if(!isOpen(assignedAt))throw new IllegalArgumentException("OUTSIDE_BUSINESS_HOURS");
        var cursor=assignedAt;
        var remaining=ATTEMPT_BUDGET;
        while(true){
            var close=closing(cursor.atZone(ZONE).toLocalDate());
            var available=Duration.between(cursor,close);
            if(remaining.compareTo(available)<=0)return cursor.plus(remaining);
            remaining=remaining.minus(available);
            cursor=nextOpen(close);
        }
    }

    /** Remaining business time; no expiry side effects or wall-clock shortcuts. */
    public Duration remaining(Instant assignedAt,Instant observedAt){
        Objects.requireNonNull(observedAt);
        var end=deadline(assignedAt);
        if(observedAt.isBefore(assignedAt))
            throw new IllegalArgumentException("OBSERVATION_BEFORE_ASSIGNMENT");
        if(!observedAt.isBefore(end))return Duration.ZERO;
        var cursor=assignedAt;
        var remaining=ATTEMPT_BUDGET;
        while(cursor.isBefore(observedAt)){
            var close=closing(cursor.atZone(ZONE).toLocalDate());
            var until=observedAt.isBefore(close)?observedAt:close;
            remaining=remaining.minus(Duration.between(cursor,until));
            if(!observedAt.isAfter(close))break;
            cursor=nextOpen(close);
        }
        return remaining;
    }
}


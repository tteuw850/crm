package com.atlantic.crm.routing;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BusinessCalendarTest {
    final LocalDate MONDAY=LocalDate.of(2026,11,30), FRIDAY=MONDAY.plusDays(4);
    final BusinessCalendar calendar=new BusinessCalendar(Set.of());
    Instant at(LocalDate date,int h,int m){return date.atTime(h,m).atZone(BusinessCalendar.ZONE).toInstant();}
    @Test void beforeOpeningWaits(){
        var start=at(MONDAY,7,59);
        assertFalse(calendar.isOpen(start));assertEquals(at(MONDAY,8,0),calendar.nextOpen(start));
        assertThrows(IllegalArgumentException.class,()->calendar.deadline(start));
    }
    @Test void openingInclusiveAndClosingExclusive(){
        assertTrue(calendar.isOpen(at(MONDAY,8,0)));assertFalse(calendar.isOpen(at(MONDAY,18,0)));
        assertEquals(at(MONDAY.plusDays(1),8,0),calendar.nextOpen(at(MONDAY,18,0)));
    }
    @Test void fiveMinutesAndNoLunchBreak(){
        var assigned=at(MONDAY,12,30);
        assertEquals(assigned,calendar.nextOpen(assigned));assertEquals(at(MONDAY,12,35),calendar.deadline(assigned));
    }
    @Test void exactClosingDeadline(){
        assertEquals(at(MONDAY,18,0),calendar.deadline(at(MONDAY,17,55)));
        assertEquals(Duration.ZERO,calendar.remaining(at(MONDAY,17,55),at(MONDAY,18,0)));
    }
    @Test void remainingPausesOvernight(){
        var assigned=at(MONDAY,17,58);
        assertEquals(at(MONDAY.plusDays(1),8,3),calendar.deadline(assigned));
        assertEquals(Duration.ofMinutes(3),calendar.remaining(assigned,at(MONDAY,22,0)));
        assertEquals(Duration.ofMinutes(3),calendar.remaining(assigned,at(MONDAY.plusDays(1),8,0)));
        assertEquals(Duration.ofMinutes(1),calendar.remaining(assigned,at(MONDAY.plusDays(1),8,2)));
    }
    @Test void weekendAndMondayHoliday(){
        var mondayAfter=FRIDAY.plusDays(3);
        var holidayCalendar=new BusinessCalendar(Set.of(mondayAfter));
        var assigned=at(FRIDAY,17,58);
        assertEquals(at(mondayAfter.plusDays(1),8,3),holidayCalendar.deadline(assigned));
        assertEquals(Duration.ofMinutes(3),holidayCalendar.remaining(assigned,at(mondayAfter,13,0)));
        assertFalse(holidayCalendar.isOpen(at(mondayAfter,12,30)));
    }
    @Test void friday1758WithMondayHolidayExpiresTuesday0803(){
        var friday=LocalDate.of(2026,12,4);
        var monday=LocalDate.of(2026,12,7);
        var tuesday=LocalDate.of(2026,12,8);
        var c=new BusinessCalendar(Set.of(monday));
        var assigned=at(friday,17,58);
        assertEquals(DayOfWeek.FRIDAY,friday.getDayOfWeek());
        assertEquals(DayOfWeek.MONDAY,monday.getDayOfWeek());
        assertEquals(DayOfWeek.TUESDAY,tuesday.getDayOfWeek());
        assertEquals(Instant.parse("2026-12-08T11:03:00Z"),c.deadline(assigned));
        assertEquals(Duration.ofMinutes(3),c.remaining(assigned,at(monday,17,59)));
        assertEquals(Duration.ofMinutes(3),c.remaining(assigned,at(tuesday,8,0)));
        assertEquals(Duration.ofSeconds(1),c.remaining(assigned,at(tuesday,8,2).plusSeconds(59)));
        assertEquals(Duration.ZERO,c.remaining(assigned,at(tuesday,8,3)));
    }
    @Test void weekendAndConsecutiveHolidays(){
        var mondayAfter=FRIDAY.plusDays(3);
        var c=new BusinessCalendar(Set.of(mondayAfter,mondayAfter.plusDays(1)));
        assertEquals(at(mondayAfter.plusDays(2),8,0),c.nextOpen(at(FRIDAY.plusDays(1),11,0)));
    }
    @Test void expiryClampsToZero(){
        var assigned=at(MONDAY,12,30);
        assertEquals(Duration.ZERO,calendar.remaining(assigned,at(MONDAY,12,35)));
        assertEquals(Duration.ZERO,calendar.remaining(assigned,at(MONDAY.plusDays(20),12,0)));
    }
    @Test void preciseSubMinuteBudget(){
        var assigned=at(MONDAY,17,59).plusSeconds(30);
        assertEquals(at(MONDAY.plusDays(1),8,4).plusSeconds(30),calendar.deadline(assigned));
        assertEquals(Duration.ofSeconds(270),calendar.remaining(assigned,at(MONDAY,18,0)));
    }
    @Test void usesSaoPauloLocalDateRatherThanUtc(){
        var instant=Instant.parse("2026-11-30T10:59:00Z");
        assertFalse(calendar.isOpen(instant));assertEquals(Instant.parse("2026-11-30T11:00:00Z"),calendar.nextOpen(instant));
    }
    @Test void rejectsObservationBeforeEffectiveAssignment(){
        var assigned=at(MONDAY,8,0);
        assertThrows(IllegalArgumentException.class,()->calendar.remaining(assigned,assigned.minusSeconds(1)));
    }
    @Test void holidaySnapshotIsImmutable(){
        var mutable=new HashSet<LocalDate>();var c=new BusinessCalendar(mutable);mutable.add(MONDAY);
        assertTrue(c.isOpen(at(MONDAY,12,0)));
    }
}



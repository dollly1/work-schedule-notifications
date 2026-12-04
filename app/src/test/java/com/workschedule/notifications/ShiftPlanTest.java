package com.workschedule.notifications;

import org.junit.Test;
import java.time.*;
import static org.junit.Assert.*;

public class ShiftPlanTest {
    private final ShiftPlan plan = new ShiftPlan(LocalDate.of(2026,12,30),
        LocalTime.of(8,0), LocalTime.of(20,0), LocalTime.of(20,0), LocalTime.of(8,0));

    @Test public void nightCrossesYearBoundaryAndEndsOnRecoveryDay() {
        ZonedDateTime start = ZonedDateTime.parse("2026-12-31T20:00Z");
        assertFalse(plan.workingAt(start.minusNanos(1)));
        assertTrue(plan.workingAt(start));
        assertTrue(plan.workingAt(start.plusHours(5)));
        assertFalse(plan.workingAt(start.plusHours(12)));
        assertEquals(start.plusHours(12), plan.nextChange(start));
        assertEquals(start.plusHours(60), plan.nextChange(start.plusHours(12)));
    }

    @Test public void datesBeforeAnchorFollowSameCycle() {
        assertEquals(ShiftPlan.Shift.OFF, plan.shift(plan.anchor().minusDays(1)));
        assertEquals(ShiftPlan.Shift.DAY, plan.shift(plan.anchor().minusDays(4)));
    }
}

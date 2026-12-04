package com.workschedule.notifications;

import java.time.*;
import java.time.temporal.ChronoUnit;

record ShiftPlan(LocalDate anchor, LocalTime dayStart, LocalTime dayEnd,
                 LocalTime nightStart, LocalTime nightEnd) {
    enum Shift {
        DAY("День"), NIGHT("Ночь"), RECOVERY("Отсыпной"), OFF("Выходной");

        final String label;
        Shift(String label) { this.label = label; }
    }

    ShiftPlan {
        if (!dayStart.isBefore(dayEnd) || !nightEnd.isBefore(nightStart)) {
            throw new IllegalArgumentException("Дневная смена должна заканчиваться в тот же день, ночная — на следующий.");
        }
    }

    Shift shift(LocalDate date) {
        return Shift.values()[Math.floorMod(ChronoUnit.DAYS.between(anchor, date), 4)];
    }

    boolean workingAt(ZonedDateTime dateTime) {
        LocalDate date = dateTime.toLocalDate();
        return switch (shift(date)) {
            case DAY -> contains(dateTime, date, dayStart, date, dayEnd);
            case NIGHT -> contains(dateTime, date, nightStart, date.plusDays(1), nightEnd);
            case RECOVERY -> contains(dateTime, date.minusDays(1), nightStart, date, nightEnd);
            case OFF -> false;
        };
    }

    ZonedDateTime nextChange(ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        for (int offset = 0; offset <= 4; offset++) {
            LocalDate date = today.plusDays(offset);
            ZonedDateTime[] boundaries = switch (shift(date)) {
                case DAY -> new ZonedDateTime[]{date.atTime(dayStart).atZone(now.getZone()),
                    date.atTime(dayEnd).atZone(now.getZone())};
                case NIGHT -> new ZonedDateTime[]{date.atTime(nightStart).atZone(now.getZone())};
                case RECOVERY -> new ZonedDateTime[]{date.atTime(nightEnd).atZone(now.getZone())};
                case OFF -> new ZonedDateTime[0];
            };
            for (ZonedDateTime boundary : boundaries) {
                if (boundary.isAfter(now) && workingAt(boundary.minusNanos(1)) != workingAt(boundary)) {
                    return boundary;
                }
            }
        }
        throw new IllegalStateException("Нет перехода в пределах цикла");
    }

    private boolean contains(ZonedDateTime now, LocalDate startDate, LocalTime start,
                             LocalDate endDate, LocalTime end) {
        return !now.isBefore(startDate.atTime(start).atZone(now.getZone()))
            && now.isBefore(endDate.atTime(end).atZone(now.getZone()));
    }
}

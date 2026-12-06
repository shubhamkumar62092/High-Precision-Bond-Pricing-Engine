package com.yubi.bond;

import java.time.LocalDate;

public enum BusinessDayConvention {
    NONE, FOLLOWING, MODIFIED_FOLLOWING, PRECEDING;

    public LocalDate adjust(LocalDate d, HolidayCalendar cal) {
        if (this == NONE || cal.isBusinessDay(d)) return d;
        return switch (this) {
            case FOLLOWING -> roll(d, cal, 1);
            case PRECEDING -> roll(d, cal, -1);
            case MODIFIED_FOLLOWING -> {
                LocalDate f = roll(d, cal, 1);
                yield f.getMonth() == d.getMonth() ? f : roll(d, cal, -1);
            }
            default -> d;
        };
    }

    private static LocalDate roll(LocalDate d, HolidayCalendar cal, int step) {
        LocalDate x = d;
        for (int i = 0; i < 31 && !cal.isBusinessDay(x); i++) x = x.plusDays(step);
        if (!cal.isBusinessDay(x)) throw new IllegalStateException("no business day within 31 days of " + d);
        return x;
    }
}

package com.yubi.bond;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/** Saturday/Sunday weekends plus an explicit holiday set. */
public record HolidayCalendar(Set<LocalDate> holidays) {
    public static final HolidayCalendar WEEKENDS_ONLY = new HolidayCalendar(Set.of());

    public HolidayCalendar {
        holidays = Set.copyOf(holidays);
    }

    public boolean isBusinessDay(LocalDate d) {
        DayOfWeek w = d.getDayOfWeek();
        return w != DayOfWeek.SATURDAY && w != DayOfWeek.SUNDAY && !holidays.contains(d);
    }
}

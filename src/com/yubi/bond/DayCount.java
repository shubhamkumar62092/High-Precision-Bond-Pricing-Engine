package com.yubi.bond;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;

/** Day-count conventions. All fractions are exact rational numbers rounded once at 50 digits. */
public enum DayCount {
    ACT_360,
    ACT_365F,
    ACT_ACT_ISDA,
    /** Needs the reference (regular) coupon period and frequency. */
    ACT_ACT_ICMA,
    /** 30/360 US (NASD / Bond Basis) including end-of-February rules. */
    THIRTY_360,
    /** 30E/360 (Eurobond basis). */
    THIRTY_E_360;

    public BigDecimal yearFraction(LocalDate a, LocalDate b, LocalDate refStart, LocalDate refEnd, int freq) {
        if (b.isBefore(a)) throw new IllegalArgumentException("end " + b + " before start " + a);
        return switch (this) {
            case ACT_360 -> ratio(days(a, b), 360);
            case ACT_365F -> ratio(days(a, b), 365);
            case ACT_ACT_ISDA -> isda(a, b);
            case ACT_ACT_ICMA -> {
                if (refStart == null || refEnd == null) throw new IllegalArgumentException("ICMA needs a reference period");
                yield ratio(days(a, b), (long) freq * days(refStart, refEnd));
            }
            case THIRTY_360 -> ratio(thirty360Us(a, b), 360);
            case THIRTY_E_360 -> {
                int d1 = Math.min(a.getDayOfMonth(), 30);
                int d2 = Math.min(b.getDayOfMonth(), 30);
                yield ratio(thirty(a, b, d1, d2), 360);
            }
        };
    }

    private static long days(LocalDate a, LocalDate b) {
        return ChronoUnit.DAYS.between(a, b);
    }

    private static BigDecimal ratio(long num, long den) {
        return BigDecimal.valueOf(num).divide(BigDecimal.valueOf(den), BigMath.MC);
    }

    private static BigDecimal isda(LocalDate a, LocalDate b) {
        if (a.getYear() == b.getYear()) return ratio(days(a, b), a.lengthOfYear());
        LocalDate startNext = LocalDate.of(a.getYear() + 1, 1, 1);
        LocalDate endYearStart = LocalDate.of(b.getYear(), 1, 1);
        BigDecimal first = ratio(days(a, startNext), a.lengthOfYear());
        BigDecimal mid = BigDecimal.valueOf(b.getYear() - a.getYear() - 1L);
        BigDecimal last = ratio(days(endYearStart, b), b.lengthOfYear());
        return first.add(mid).add(last);
    }

    private static boolean lastDayOfFeb(LocalDate d) {
        return d.getMonthValue() == 2 && d.equals(d.with(TemporalAdjusters.lastDayOfMonth()));
    }

    private static long thirty360Us(LocalDate a, LocalDate b) {
        int d1 = a.getDayOfMonth();
        int d2 = b.getDayOfMonth();
        if (lastDayOfFeb(a) && lastDayOfFeb(b)) d2 = 30;
        if (lastDayOfFeb(a)) d1 = 30;
        if (d2 == 31 && d1 >= 30) d2 = 30;
        if (d1 == 31) d1 = 30;
        return thirty(a, b, d1, d2);
    }

    private static long thirty(LocalDate a, LocalDate b, int d1, int d2) {
        return 360L * (b.getYear() - a.getYear()) + 30L * (b.getMonthValue() - a.getMonthValue()) + (d2 - d1);
    }
}

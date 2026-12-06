package com.yubi.bond;

import java.math.BigDecimal;
import java.time.LocalDate;

public class DayCountTest {
    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static BigDecimal yf(DayCount dc, String a, String b) {
        return dc.yearFraction(d(a), d(b), null, null, 2);
    }

    private static BigDecimal frac(long n, long den) {
        return BigDecimal.valueOf(n).divide(BigDecimal.valueOf(den), BigMath.MC);
    }

    @Test
    public void act360And365Fixed() {
        Check.near(frac(181, 360), yf(DayCount.ACT_360, "2026-01-01", "2026-07-01"), "1e-30", "ACT/360");
        Check.near(frac(181, 365), yf(DayCount.ACT_365F, "2026-01-01", "2026-07-01"), "1e-30", "ACT/365F");
        Check.near(frac(366, 365), yf(DayCount.ACT_365F, "2023-12-31", "2024-12-31"), "1e-30", "ACT/365F spans leap day");
    }

    @Test
    public void thirty360UsRules() {
        Check.near(frac(31, 360), yf(DayCount.THIRTY_360, "2025-01-31", "2025-03-01"), "1e-30", "Jan31->Mar1");
        Check.near("0.5", yf(DayCount.THIRTY_360, "2025-02-28", "2025-08-31"), "1e-30", "EOM Feb -> 31st is 180 days");
        Check.near("1", yf(DayCount.THIRTY_360, "2024-02-29", "2025-02-28"), "1e-30", "both end-of-Feb");
        Check.near("0.5", yf(DayCount.THIRTY_360, "2025-12-31", "2026-06-30"), "1e-30", "31st -> 30th");
        Check.near("0", yf(DayCount.THIRTY_360, "2025-03-30", "2025-03-31"), "1e-30", "30th -> 31st: d2 becomes 30 (zero days)");
        Check.near(frac(2, 360), yf(DayCount.THIRTY_360, "2025-03-29", "2025-03-31"), "1e-30", "29th -> 31st: d2 stays 31");
    }

    @Test
    public void thirtyEurobond() {
        Check.near(frac(60, 360), yf(DayCount.THIRTY_E_360, "2025-01-31", "2025-03-31"), "1e-30", "30E/360");
        Check.near(frac(30, 360), yf(DayCount.THIRTY_E_360, "2025-02-01", "2025-03-01"), "1e-30", "30E/360: any whole month is 30 days");
    }

    @Test
    public void actActIsdaSplitsAtYearBoundary() {
        BigDecimal expected = frac(184, 365).add(frac(182, 366));
        Check.near(expected, yf(DayCount.ACT_ACT_ISDA, "2023-07-01", "2024-07-01"), "1e-30", "ISDA across leap year");
        Check.near("1", yf(DayCount.ACT_ACT_ISDA, "2025-01-01", "2026-01-01"), "1e-30", "whole non-leap year");
        Check.near("1", yf(DayCount.ACT_ACT_ISDA, "2024-01-01", "2025-01-01"), "1e-30", "whole leap year");
        Check.near("0", yf(DayCount.ACT_ACT_ISDA, "2025-05-05", "2025-05-05"), "1e-30", "zero length");
    }

    @Test
    public void actActIcmaUsesReferencePeriod() {
        BigDecimal r = DayCount.ACT_ACT_ICMA.yearFraction(d("2026-01-15"), d("2026-04-15"), d("2026-01-15"), d("2026-07-15"), 2);
        Check.near(frac(90, 2 * 181), r, "1e-30", "ICMA");
        Check.near("0.5", DayCount.ACT_ACT_ICMA.yearFraction(d("2026-01-15"), d("2026-07-15"), d("2026-01-15"), d("2026-07-15"), 2),
                "1e-30", "full ICMA period is exactly 1/f");
        Check.rejects(() -> yf(DayCount.ACT_ACT_ICMA, "2026-01-15", "2026-04-15"), "ICMA without reference period");
    }

    @Test
    public void reversedDatesRejected() {
        for (DayCount dc : DayCount.values())
            Check.rejects(() -> dc.yearFraction(d("2026-02-01"), d("2026-01-01"), d("2025-12-01"), d("2026-06-01"), 2),
                    "reversed dates " + dc);
    }
}

package com.yubi.bond;

import com.yubi.bond.Schedule.Period;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public class ScheduleTest {
    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static Bond bond(String rate, int f, String issue, String mat, DayCount dc, boolean eom) {
        return new Bond("T", BigDecimal.valueOf(100), new BigDecimal(rate), f, d(issue), d(mat), dc,
                BusinessDayConvention.NONE, HolidayCalendar.WEEKENDS_ONLY, BigDecimal.valueOf(100), eom);
    }

    @Test
    public void regularScheduleHasNoStub() {
        Schedule s = Schedule.generate(bond("0.08", 2, "2025-06-30", "2030-06-30", DayCount.THIRTY_360, false));
        Check.eq(10, s.periods().size(), "period count");
        Check.eq(d("2025-06-30"), s.periods().get(0).start(), "first start = issue");
        for (Period p : s.periods()) {
            Check.eq(p.refStart(), p.start(), "no stub");
            Check.near("4", p.coupon(), "1e-30", "semi 8% coupon");
        }
    }

    @Test
    public void endOfMonthRollTracksMonthEnds() {
        Schedule s = Schedule.generate(bond("0.06", 2, "2025-02-28", "2030-02-28", DayCount.THIRTY_360, true));
        List<Period> ps = s.periods();
        Check.eq(d("2029-08-31"), ps.get(ps.size() - 2).end(), "Aug EOM");
        Check.eq(d("2029-02-28"), ps.get(ps.size() - 3).end(), "Feb EOM");
        Check.eq(d("2028-02-29"), ps.get(ps.size() - 5).end(), "leap Feb EOM");
    }

    @Test
    public void noDriftWithoutEomFlag() {
        // Built from maturity each time, so 31 Aug maturity gives 28 Feb then back to 31 Aug (no drift to 28th).
        Schedule s = Schedule.generate(bond("0.06", 2, "2028-08-31", "2030-08-31", DayCount.THIRTY_360, false));
        List<Period> ps = s.periods();
        Check.eq(d("2030-02-28"), ps.get(ps.size() - 2).end(), "Feb clamp");
        Check.eq(d("2029-08-31"), ps.get(ps.size() - 3).end(), "back to 31st");
    }

    @Test
    public void shortFrontStubGetsProRatedCoupon() {
        Schedule s = Schedule.generate(bond("0.081", 2, "2026-10-20", "2032-04-30", DayCount.THIRTY_360, true));
        Period first = s.periods().get(0);
        Check.eq(d("2026-10-20"), first.start(), "stub starts at issue");
        Check.isTrue(first.refStart().isBefore(first.start()), "regular period starts before issue");
        Check.near("0.2475", first.coupon().multiply(BigDecimal.ONE), "1e-30", "11/360 of 8.1");
    }

    @Test
    public void totalCouponsOfRegularBondEqualRateTimesTenor() {
        Schedule s = Schedule.generate(bond("0.0725", 4, "2020-03-15", "2030-03-15", DayCount.ACT_ACT_ICMA, false));
        BigDecimal sum = s.periods().stream().map(Period::coupon).reduce(BigDecimal.ZERO, BigDecimal::add);
        Check.near("72.5", sum, "1e-25", "10y at 7.25%");
    }

    @Test
    public void businessDayConventions() {
        LocalDate sunday = d("2028-04-30");
        HolidayCalendar wk = HolidayCalendar.WEEKENDS_ONLY;
        Check.eq(sunday, BusinessDayConvention.NONE.adjust(sunday, wk), "none");
        Check.eq(d("2028-05-01"), BusinessDayConvention.FOLLOWING.adjust(sunday, wk), "following");
        Check.eq(d("2028-04-28"), BusinessDayConvention.PRECEDING.adjust(sunday, wk), "preceding");
        Check.eq(d("2028-04-28"), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(sunday, wk), "modified following stays in month");
        Check.eq(d("2028-04-26"), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(d("2028-04-26"), wk), "business day unchanged");
        HolidayCalendar hol = new HolidayCalendar(Set.of(d("2028-05-01")));
        Check.eq(d("2028-05-02"), BusinessDayConvention.FOLLOWING.adjust(sunday, hol), "skips weekend + holiday");
    }

    @Test
    public void invalidTermSheetsRejected() {
        Check.rejects(() -> bond("0.05", 3, "2025-01-01", "2030-01-01", DayCount.THIRTY_360, false), "bad frequency");
        Check.rejects(() -> bond("0.05", 2, "2030-01-01", "2025-01-01", DayCount.THIRTY_360, false), "maturity before issue");
        Check.rejects(() -> bond("-0.01", 2, "2025-01-01", "2030-01-01", DayCount.THIRTY_360, false), "negative coupon");
        Check.rejects(() -> bond("1.5", 2, "2025-01-01", "2030-01-01", DayCount.THIRTY_360, false), "coupon > 100%");
    }
}

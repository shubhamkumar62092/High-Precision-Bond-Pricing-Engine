package com.yubi.bond;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable coupon schedule built backwards from maturity (short front stub if needed). */
public record Schedule(List<Period> periods) {

    /**
     * refStart/refEnd: the regular period containing this accrual period (differs from start/end only
     * for a front stub). payDate: end adjusted by the business-day convention. coupon: cash amount.
     */
    public record Period(LocalDate refStart, LocalDate start, LocalDate end, LocalDate payDate, BigDecimal coupon) {}

    public Schedule {
        periods = List.copyOf(periods);
    }

    public static Schedule generate(Bond b) {
        int step = 12 / b.frequency();
        LocalDate mat = b.maturityDate();
        boolean eom = b.endOfMonth() && mat.equals(mat.with(TemporalAdjusters.lastDayOfMonth()));

        List<LocalDate> dates = new ArrayList<>();
        dates.add(mat);
        LocalDate d = mat;
        long k = 0;
        while (d.isAfter(b.issueDate())) {
            k++;
            d = mat.minusMonths(k * step); // always from maturity: no day-of-month drift
            if (eom) d = d.with(TemporalAdjusters.lastDayOfMonth());
            dates.add(d);
        }
        Collections.reverse(dates);

        List<Period> out = new ArrayList<>(dates.size() - 1);
        for (int i = 0; i + 1 < dates.size(); i++) {
            LocalDate refStart = dates.get(i);
            LocalDate end = dates.get(i + 1);
            LocalDate start = refStart.isBefore(b.issueDate()) ? b.issueDate() : refStart;
            BigDecimal yf = b.dayCount().yearFraction(start, end, refStart, end, b.frequency());
            BigDecimal coupon = b.face().multiply(b.couponRate(), BigMath.MC).multiply(yf, BigMath.MC);
            out.add(new Period(refStart, start, end, b.bdc().adjust(end, b.calendar()), coupon));
        }
        return new Schedule(out);
    }
}

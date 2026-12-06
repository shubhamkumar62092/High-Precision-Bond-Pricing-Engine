package com.yubi.bond;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Term sheet of a fixed-rate (or zero-coupon, rate = 0) bullet bond.
 * couponRate is a decimal annual rate (0.08 = 8%). redemptionPct is % of face (100 = par).
 */
public record Bond(
        String id,
        BigDecimal face,
        BigDecimal couponRate,
        int frequency,
        LocalDate issueDate,
        LocalDate maturityDate,
        DayCount dayCount,
        BusinessDayConvention bdc,
        HolidayCalendar calendar,
        BigDecimal redemptionPct,
        boolean endOfMonth) {

    public Bond {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(face, "face");
        Objects.requireNonNull(couponRate, "couponRate");
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        Objects.requireNonNull(dayCount, "dayCount");
        Objects.requireNonNull(bdc, "bdc");
        Objects.requireNonNull(calendar, "calendar");
        Objects.requireNonNull(redemptionPct, "redemptionPct");
        if (face.signum() <= 0) throw new IllegalArgumentException("face must be > 0");
        if (couponRate.signum() < 0 || couponRate.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException("couponRate must be within [0, 1]");
        if (frequency != 1 && frequency != 2 && frequency != 4 && frequency != 12)
            throw new IllegalArgumentException("frequency must be 1, 2, 4 or 12");
        if (!maturityDate.isAfter(issueDate)) throw new IllegalArgumentException("maturity must be after issue");
        if (maturityDate.getYear() - issueDate.getYear() > 100) throw new IllegalArgumentException("tenor > 100y");
        if (redemptionPct.signum() <= 0) throw new IllegalArgumentException("redemptionPct must be > 0");
    }

    /** Convenience: per-100 face, weekend-only calendar, modified-following, par redemption. */
    public static Bond fixed(String id, String couponRate, int frequency, LocalDate issue, LocalDate maturity,
                             DayCount dc) {
        return new Bond(id, BigDecimal.valueOf(100), new BigDecimal(couponRate), frequency, issue, maturity, dc,
                BusinessDayConvention.MODIFIED_FOLLOWING, HolidayCalendar.WEEKENDS_ONLY, BigDecimal.valueOf(100), false);
    }
}

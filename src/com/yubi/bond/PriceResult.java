package com.yubi.bond;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Prices are per 100 of face. Durations are in years. dv01 is the price change (per 100 face)
 * for a 1bp yield move. yieldElasticity = (dP/P)/(dy/y) = -modifiedDuration * yield.
 */
public record PriceResult(
        BigDecimal yield,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        BigDecimal macaulayDuration,
        BigDecimal modifiedDuration,
        BigDecimal convexity,
        BigDecimal dv01,
        BigDecimal yieldElasticity,
        LocalDate nextCouponDate) {

    public BigDecimal cleanRounded(int decimals) {
        return cleanPrice.setScale(decimals, RoundingMode.HALF_EVEN);
    }
}

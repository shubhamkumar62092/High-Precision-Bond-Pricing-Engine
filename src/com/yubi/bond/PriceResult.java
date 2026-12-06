package com.yubi.bond;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;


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

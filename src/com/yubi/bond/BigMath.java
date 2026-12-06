package com.yubi.bond;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Deterministic arbitrary-precision exp/ln/pow. BigDecimal has no fractional
 * power, and Math.pow is only ~1 ulp accurate, so we build it from series.
 * Internal precision is 40 significant digits; callers round for output.
 */
public final class BigMath {
    private BigMath() {}

    public static final MathContext MC = new MathContext(40, RoundingMode.HALF_EVEN);
    private static final BigDecimal EPS = new BigDecimal("1e-46");
    private static final BigDecimal REDUCED = new BigDecimal("0.015625"); // 1/64
    private static final BigDecimal LIMIT = BigDecimal.valueOf(10_000);

    /** e^x via argument halving + Taylor series + repeated squaring. */
    public static BigDecimal exp(BigDecimal x) {
        if (x.signum() == 0) return BigDecimal.ONE;
        if (x.abs().compareTo(LIMIT) > 0) throw new ArithmeticException("exp argument out of range: " + x);
        int k = 0;
        BigDecimal r = x;
        while (r.abs().compareTo(REDUCED) > 0) {
            r = r.divide(BigDecimal.TWO, MC);
            k++;
        }
        BigDecimal term = BigDecimal.ONE;
        BigDecimal sum = BigDecimal.ONE;
        for (int n = 1; n < 500; n++) {
            term = term.multiply(r, MC).divide(BigDecimal.valueOf(n), MC);
            sum = sum.add(term, MC);
            if (term.abs().compareTo(EPS) < 0) break;
        }
        for (int i = 0; i < k; i++) sum = sum.multiply(sum, MC);
        return sum;
    }

    /** Natural log via Halley iteration seeded from StrictMath (platform independent). */
    public static BigDecimal ln(BigDecimal x) {
        if (x.signum() <= 0) throw new ArithmeticException("ln of non-positive value: " + x);
        double xd = x.doubleValue();
        if (!(xd > 1e-300 && xd < 1e300)) throw new ArithmeticException("ln argument out of range: " + x);
        BigDecimal y = new BigDecimal(StrictMath.log(xd));
        // StrictMath seed is good to ~1e-16; one cubically-convergent Halley step gives ~1e-48 > 40 digits.
        for (int i = 0; i < 1; i++) {
            BigDecimal e = exp(y);
            y = y.add(BigDecimal.TWO.multiply(x.subtract(e, MC), MC).divide(x.add(e, MC), MC), MC);
        }
        return y;
    }

    public static BigDecimal pow(BigDecimal base, BigDecimal exponent) {
        return exp(exponent.multiply(ln(base), MC));
    }
}

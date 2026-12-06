package com.yubi.bond;

import java.math.BigDecimal;
import java.util.List;

/**
 * Continuously-compounded zero curve, linear interpolation in rate, flat extrapolation.
 * times are in years (ascending, strictly).
 */
public record YieldCurve(List<BigDecimal> times, List<BigDecimal> rates) {

    public YieldCurve {
        times = List.copyOf(times);
        rates = List.copyOf(rates);
        if (times.isEmpty() || times.size() != rates.size()) throw new IllegalArgumentException("bad curve points");
        for (int i = 1; i < times.size(); i++)
            if (times.get(i).compareTo(times.get(i - 1)) <= 0)
                throw new IllegalArgumentException("curve times must be strictly increasing");
        if (times.get(0).signum() < 0) throw new IllegalArgumentException("negative tenor");
    }

    public BigDecimal zero(BigDecimal t) {
        int n = times.size();
        if (t.compareTo(times.get(0)) <= 0) return rates.get(0);
        if (t.compareTo(times.get(n - 1)) >= 0) return rates.get(n - 1);
        int hi = 1;
        while (times.get(hi).compareTo(t) < 0) hi++;
        BigDecimal t0 = times.get(hi - 1), t1 = times.get(hi);
        BigDecimal w = t.subtract(t0).divide(t1.subtract(t0), BigMath.MC);
        BigDecimal r0 = rates.get(hi - 1), r1 = rates.get(hi);
        return r0.add(r1.subtract(r0).multiply(w, BigMath.MC), BigMath.MC);
    }
}

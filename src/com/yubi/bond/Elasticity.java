package com.yubi.bond;

/**
 * Price elasticity of demand from market observations (price, executed/RFQ quantity).
 * Constant-elasticity model Q = A * P^e  =>  ln Q = ln A + e ln P, fitted by OLS.
 *
 * (The other bond "price elasticity" - price sensitivity to yield - is in PriceResult.yieldElasticity.)
 */
public final class Elasticity {
    private Elasticity() {}

    public record Estimate(double elasticity, double intercept, double stdError, double r2,
                           double ciLow, double ciHigh, int n) {}

    private static final double[] T95 = {
        12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228, 2.201, 2.179, 2.160, 2.145, 2.131,
        2.120, 2.110, 2.101, 2.093, 2.086, 2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.048, 2.045, 2.042};

    public static Estimate fitLogLog(double[] price, double[] qty) {
        int n = price.length;
        if (n != qty.length) throw new IllegalArgumentException("length mismatch");
        if (n < 3) throw new IllegalArgumentException("need at least 3 observations");
        double[] x = new double[n], y = new double[n];
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) {
            if (!(price[i] > 0) || !(qty[i] > 0)) throw new IllegalArgumentException("price and quantity must be > 0");
            x[i] = StrictMath.log(price[i]);
            y[i] = StrictMath.log(qty[i]);
            mx += x[i];
            my += y[i];
        }
        mx /= n;
        my /= n;
        double sxx = 0, sxy = 0, syy = 0;
        for (int i = 0; i < n; i++) {
            sxx += (x[i] - mx) * (x[i] - mx);
            sxy += (x[i] - mx) * (y[i] - my);
            syy += (y[i] - my) * (y[i] - my);
        }
        if (sxx < 1e-18) throw new IllegalArgumentException("prices have no variation; elasticity unidentified");
        double e = sxy / sxx;
        double a = my - e * mx;
        double sse = 0;
        for (int i = 0; i < n; i++) {
            double r = y[i] - (a + e * x[i]);
            sse += r * r;
        }
        double se = StrictMath.sqrt(sse / (n - 2) / sxx);
        double r2 = syy < 1e-18 ? 1.0 : 1 - sse / syy;
        int df = n - 2;
        double t = df <= 30 ? T95[df - 1] : df <= 120 ? 2.0 : 1.96;
        return new Estimate(e, a, se, r2, e - t * se, e + t * se, n);
    }

    /** Midpoint (arc) elasticity between two observations. */
    public static double arc(double p1, double q1, double p2, double q2) {
        if (p1 + p2 == 0 || q1 + q2 == 0 || p1 == p2) throw new IllegalArgumentException("degenerate arc");
        return ((q2 - q1) / ((q1 + q2) / 2)) / ((p2 - p1) / ((p1 + p2) / 2));
    }

    /**
     * Profit-maximising price for constant elasticity e (< -1) and unit cost c: p* = c * e / (1 + e).
     * Returns NaN when demand is inelastic (e >= -1): no finite optimum, raise the price.
     */
    public static double optimalPrice(double unitCost, double e) {
        return e < -1 ? unitCost * e / (1 + e) : Double.NaN;
    }
}

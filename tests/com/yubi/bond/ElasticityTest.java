package com.yubi.bond;

import java.util.Random;

public class ElasticityTest {
    @Test
    public void recoversExactConstantElasticity() {
        double[] p = new double[20], q = new double[20];
        for (int i = 0; i < 20; i++) {
            p[i] = 98 + i * 0.4;
            q[i] = 1e9 * Math.pow(p[i], -2.0);
        }
        Elasticity.Estimate e = Elasticity.fitLogLog(p, q);
        Check.near(-2.0, e.elasticity(), 1e-9, "elasticity");
        Check.near(1.0, e.r2(), 1e-12, "r2");
        Check.near(0.0, e.stdError(), 1e-9, "stdErr");
    }

    @Test
    public void confidenceIntervalCoversTruthOnNoisyData() {
        Random rnd = new Random(3);
        int covered = 0, trials = 200;
        for (int t = 0; t < trials; t++) {
            double[] p = new double[40], q = new double[40];
            for (int i = 0; i < 40; i++) {
                p[i] = 100 + rnd.nextDouble() * 6;
                q[i] = 5e6 * Math.pow(p[i] / 103, -30.0) * Math.exp(rnd.nextGaussian() * 0.15);
            }
            Elasticity.Estimate e = Elasticity.fitLogLog(p, q);
            if (e.ciLow() <= -30.0 && -30.0 <= e.ciHigh()) covered++;
        }
        Check.isTrue(covered >= 0.91 * trials, "95% CI should cover truth ~95% of the time, got " + covered + "/" + trials);
    }

    @Test
    public void arcElasticityAndOptimalPrice() {
        Check.near(-1.10526315789, Elasticity.arc(10, 100, 11, 90), 1e-9, "midpoint elasticity");
        Check.near(150.0, Elasticity.optimalPrice(100, -3), 1e-12, "p* = c e/(1+e)");
        Check.isTrue(Double.isNaN(Elasticity.optimalPrice(100, -0.5)), "inelastic demand has no finite optimum");
        Check.isTrue(Double.isNaN(Elasticity.optimalPrice(100, -1.0)), "unit elasticity has no finite optimum");
    }

    @Test
    public void degenerateInputsRejected() {
        Check.rejects(() -> Elasticity.fitLogLog(new double[] {1, 2}, new double[] {1, 2}), "n < 3");
        Check.rejects(() -> Elasticity.fitLogLog(new double[] {5, 5, 5}, new double[] {1, 2, 3}), "no price variation");
        Check.rejects(() -> Elasticity.fitLogLog(new double[] {1, 2, 3}, new double[] {1, 0, 3}), "zero quantity");
        Check.rejects(() -> Elasticity.fitLogLog(new double[] {1, -2, 3}, new double[] {1, 2, 3}), "negative price");
        Check.rejects(() -> Elasticity.fitLogLog(new double[] {1, 2, 3}, new double[] {1, 2}), "length mismatch");
        Check.rejects(() -> Elasticity.arc(10, 100, 10, 90), "identical prices");
    }
}

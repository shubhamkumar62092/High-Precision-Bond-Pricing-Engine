package com.yubi.bond;

import java.math.BigDecimal;

/** Tiny assertion helpers. */
final class Check {
    private Check() {}

    static void isTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    static void eq(Object expected, Object actual, String msg) {
        if (!expected.equals(actual)) throw new AssertionError(msg + ": expected " + expected + " but was " + actual);
    }

    static void near(String expected, BigDecimal actual, String tol, String msg) {
        near(new BigDecimal(expected), actual, tol, msg);
    }

    static void near(BigDecimal expected, BigDecimal actual, String tol, String msg) {
        BigDecimal d = expected.subtract(actual).abs();
        if (d.compareTo(new BigDecimal(tol)) > 0)
            throw new AssertionError(msg + ": expected " + expected.toPlainString() + " but was " + actual.toPlainString()
                    + " (|diff| " + d.round(new java.math.MathContext(3)) + " > " + tol + ")");
    }

    static void near(double expected, double actual, double tol, String msg) {
        if (!(Math.abs(expected - actual) <= tol))
            throw new AssertionError(msg + ": expected " + expected + " but was " + actual + " (tol " + tol + ")");
    }

    static void rejects(Runnable r, String msg) {
        try {
            r.run();
        } catch (IllegalArgumentException | ArithmeticException expected) {
            return;
        }
        throw new AssertionError(msg + ": expected the call to be rejected");
    }
}

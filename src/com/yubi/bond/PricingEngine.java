package com.yubi.bond;

import com.yubi.bond.Schedule.Period;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deterministic, thread-safe bond pricing engine (street-convention yield, compound at coupon frequency).
 *
 * Dirty(y) = sum_j CF_j * v^(n0 + j),  v = 1/(1 + y/f)
 *   n0 = yf(settle, end of current period) / yf(regular current period)   (fraction of a period remaining)
 *   accrued = face * rate * yf(period start, settle)
 *   clean = dirty - accrued
 * A cash flow dated on the settlement date belongs to the seller.
 */
public final class PricingEngine {
    private static final MathContext MC = BigMath.MC;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal BP = new BigDecimal("0.0001");
    private static final BigDecimal TOL = new BigDecimal("1e-24");
    private static final int OUT_SCALE = 12;
    private static final int MAX_CACHE = 50_000;

    private final Map<Bond, Schedule> cache = new ConcurrentHashMap<>();

    public Schedule schedule(Bond b) {
        if (cache.size() > MAX_CACHE) cache.clear();
        return cache.computeIfAbsent(b, Schedule::generate);
    }

    // ---------------------------------------------------------------- public API

    public PriceResult priceFromYield(Bond b, LocalDate settle, BigDecimal yield) {
        Objects.requireNonNull(yield, "yield");
        return build(state(b, settle), yield);
    }

    /** Yield for a quoted clean price (per 100 face). */
    public BigDecimal yieldFromCleanPrice(Bond b, LocalDate settle, BigDecimal cleanPer100) {
        if (cleanPer100.signum() <= 0) throw new IllegalArgumentException("price must be > 0");
        State st = state(b, settle);
        BigDecimal target = cleanPer100.multiply(b.face(), MC).divide(HUNDRED, MC).add(st.accrued(), MC);
        return solveYield(st, target);
    }

    public BigDecimal accruedInterestPer100(Bond b, LocalDate settle) {
        State st = state(b, settle);
        return st.accrued().multiply(HUNDRED, MC).divide(b.face(), MC).setScale(OUT_SCALE, RoundingMode.HALF_EVEN);
    }

    /** Price off a zero curve plus a parallel spread (bp); analytics are reported at the implied yield. */
    public PriceResult priceFromCurve(Bond b, LocalDate settle, YieldCurve curve, BigDecimal spreadBp) {
        State st = state(b, settle);
        BigDecimal spread = spreadBp.multiply(BP, MC);
        BigDecimal pv = BigDecimal.ZERO;
        List<Period> ps = st.remaining();
        for (int j = 0; j < ps.size(); j++) {
            Period p = ps.get(j);
            BigDecimal t = p.payDate().isAfter(settle)
                    ? DayCount.ACT_365F.yearFraction(settle, p.payDate(), null, null, 1)
                    : BigDecimal.ZERO;
            BigDecimal z = curve.zero(t).add(spread, MC);
            BigDecimal df = BigMath.exp(z.multiply(t, MC).negate());
            pv = pv.add(cashAt(st, j).multiply(df, MC), MC);
        }
        return build(st, solveYield(st, pv));
    }

    public List<CashFlow> cashFlows(Bond b, LocalDate settle) {
        State st = state(b, settle);
        List<CashFlow> out = new ArrayList<>();
        List<Period> ps = st.remaining();
        for (int j = 0; j < ps.size(); j++) {
            Period p = ps.get(j);
            out.add(new CashFlow(p.payDate(), p.coupon(), CashFlow.Type.COUPON));
        }
        Period last = ps.get(ps.size() - 1);
        out.add(new CashFlow(last.payDate(), redemption(b), CashFlow.Type.PRINCIPAL));
        return out;
    }

    // ---------------------------------------------------------------- internals

    private record State(Bond bond, List<Period> remaining, BigDecimal n0, BigDecimal accrued) {}

    private record Pv(BigDecimal pv, BigDecimal s1, BigDecimal s2, BigDecimal v) {}

    private State state(Bond b, LocalDate settle) {
        Objects.requireNonNull(b, "bond");
        Objects.requireNonNull(settle, "settle");
        if (settle.isBefore(b.issueDate())) throw new IllegalArgumentException("settlement before issue date");
        if (!settle.isBefore(b.maturityDate())) throw new IllegalArgumentException("settlement on or after maturity");
        List<Period> ps = schedule(b).periods();
        int idx = 0;
        while (!ps.get(idx).end().isAfter(settle)) idx++;
        Period cur = ps.get(idx);
        DayCount dc = b.dayCount();
        int f = b.frequency();
        BigDecimal regular = dc.yearFraction(cur.refStart(), cur.end(), cur.refStart(), cur.end(), f);
        BigDecimal n0 = dc.yearFraction(settle, cur.end(), cur.refStart(), cur.end(), f).divide(regular, MC);
        BigDecimal accrued = b.face().multiply(b.couponRate(), MC)
                .multiply(dc.yearFraction(cur.start(), settle, cur.refStart(), cur.end(), f), MC);
        return new State(b, ps.subList(idx, ps.size()), n0, accrued);
    }

    private static BigDecimal redemption(Bond b) {
        return b.face().multiply(b.redemptionPct(), MC).divide(HUNDRED, MC);
    }

    private static BigDecimal cashAt(State st, int j) {
        BigDecimal cf = st.remaining().get(j).coupon();
        return j == st.remaining().size() - 1 ? cf.add(redemption(st.bond()), MC) : cf;
    }

    private Pv pv(State st, BigDecimal y) {
        BigDecimal fb = BigDecimal.valueOf(st.bond().frequency());
        BigDecimal base = BigDecimal.ONE.add(y.divide(fb, MC), MC);
        if (base.signum() <= 0) throw new IllegalArgumentException("yield must exceed -" + st.bond().frequency() * 100 + "%");
        BigDecimal v = BigDecimal.ONE.divide(base, MC);
        BigDecimal vn = BigMath.exp(st.n0().negate().multiply(BigMath.ln(base), MC));
        BigDecimal pv = BigDecimal.ZERO, s1 = BigDecimal.ZERO, s2 = BigDecimal.ZERO;
        BigDecimal n = st.n0();
        for (int j = 0; j < st.remaining().size(); j++) {
            BigDecimal t = cashAt(st, j).multiply(vn, MC);
            BigDecimal tn = t.multiply(n, MC);
            pv = pv.add(t, MC);
            s1 = s1.add(tn, MC);
            s2 = s2.add(tn.multiply(n.add(BigDecimal.ONE), MC), MC);
            vn = vn.multiply(v, MC);
            n = n.add(BigDecimal.ONE);
        }
        return new Pv(pv, s1, s2, v);
    }

    private PriceResult build(State st, BigDecimal y) {
        Pv r = pv(st, y);
        BigDecimal fb = BigDecimal.valueOf(st.bond().frequency());
        BigDecimal p = r.pv();
        BigDecimal mac = r.s1().divide(p.multiply(fb, MC), MC);
        BigDecimal mod = mac.multiply(r.v(), MC);
        BigDecimal conv = r.s2().multiply(r.v().multiply(r.v(), MC), MC).divide(p.multiply(fb, MC).multiply(fb, MC), MC);
        BigDecimal scale = HUNDRED.divide(st.bond().face(), MC);
        BigDecimal dirty = p.multiply(scale, MC);
        BigDecimal accr = st.accrued().multiply(scale, MC);
        BigDecimal clean = dirty.subtract(accr, MC);
        BigDecimal dv01 = mod.multiply(dirty, MC).multiply(BP, MC);
        BigDecimal elast = mod.multiply(y, MC).negate();
        return new PriceResult(
                y.setScale(16, RoundingMode.HALF_EVEN), s(clean), s(dirty), s(accr), s(mac), s(mod), s(conv), s(dv01),
                s(elast), st.remaining().get(0).end());
    }

    private static BigDecimal s(BigDecimal x) {
        return x.setScale(OUT_SCALE, RoundingMode.HALF_EVEN);
    }

    /** Bracketed Newton: dirty price is strictly decreasing and convex in y, so this always converges. */
    private BigDecimal solveYield(State st, BigDecimal target) {
        if (target.signum() <= 0) throw new IllegalArgumentException("target price must be > 0");
        BigDecimal fb = BigDecimal.valueOf(st.bond().frequency());
        BigDecimal lo = new BigDecimal("-0.5");
        BigDecimal hi = BigDecimal.ONE;
        if (pv(st, lo).pv().compareTo(target) < 0)
            throw new IllegalArgumentException("price implies yield below -50%");
        while (pv(st, hi).pv().compareTo(target) > 0) {
            if (hi.compareTo(BigDecimal.valueOf(1000)) >= 0) throw new IllegalArgumentException("price implies yield above 100000%");
            lo = hi;
            hi = hi.multiply(BigDecimal.TWO);
        }
        BigDecimal y = st.bond().couponRate().max(lo).min(hi);
        if (y.compareTo(lo) <= 0 || y.compareTo(hi) >= 0) y = lo.add(hi).divide(BigDecimal.TWO, MC);
        for (int it = 0; it < 200; it++) {
            Pv r = pv(st, y);
            BigDecimal fy = r.pv().subtract(target, MC);
            if (fy.signum() == 0) return y.setScale(16, RoundingMode.HALF_EVEN);
            if (fy.signum() > 0) lo = y; else hi = y;
            BigDecimal d = r.s1().multiply(r.v(), MC).divide(fb, MC).negate();
            BigDecimal next = d.signum() == 0 ? null : y.subtract(fy.divide(d, MC), MC);
            if (next == null || next.compareTo(lo) <= 0 || next.compareTo(hi) >= 0)
                next = lo.add(hi).divide(BigDecimal.TWO, MC);
            boolean done = next.subtract(y).abs().compareTo(TOL) < 0;
            y = next;
            if (done) break;
        }
        return y.setScale(16, RoundingMode.HALF_EVEN);
    }
}

package com.yubi.bond;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class PricingTest {
    private final PricingEngine engine = new PricingEngine();

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    private static Bond bond(String rate, int f, String issue, String mat, DayCount dc) {
        return Bond.fixed("T", rate, f, d(issue), d(mat), dc);
    }

    // ------------------------------------------------------------ closed-form parity

    @Test
    public void textbookTenYearEightPercentAtTenPercentYield() {
        Bond b = bond("0.08", 2, "2020-06-30", "2030-06-30", DayCount.THIRTY_360);
        PriceResult r = engine.priceFromYield(b, d("2020-06-30"), bd("0.10"));
        Check.near("87.5378", r.cleanPrice(), "0.00005", "published value 87.5378");
        // exact independent evaluation with integer powers only
        BigDecimal v = BigDecimal.ONE.divide(bd("1.05"), new MathContext(60));
        BigDecimal expected = BigDecimal.ZERO;
        for (int k = 1; k <= 20; k++) {
            BigDecimal cf = k == 20 ? bd("104") : bd("4");
            expected = expected.add(cf.multiply(v.pow(k, new MathContext(60))), new MathContext(60));
        }
        Check.near(expected, r.cleanPrice(), "1e-11", "matches independent closed form to output precision");
        Check.near("0", r.accruedInterest(), "1e-30", "no accrual on coupon date");
    }

    @Test
    public void parBondPricesAtParForEveryFrequencyAndRegularConvention() {
        for (int f : new int[] {1, 2, 4, 12}) {
            for (DayCount dc : new DayCount[] {DayCount.THIRTY_360, DayCount.THIRTY_E_360, DayCount.ACT_ACT_ICMA}) {
                Bond b = bond("0.0675", f, "2024-03-15", "2034-03-15", dc);
                PriceResult r = engine.priceFromYield(b, d("2024-03-15"), bd("0.0675"));
                Check.near("100", r.cleanPrice(), "1e-10", "par at coupon yield f=" + f + " " + dc);
            }
        }
    }

    @Test
    public void zeroCouponMatchesClosedForm() {
        Bond b = bond("0", 1, "2026-01-10", "2029-01-10", DayCount.ACT_ACT_ICMA);
        PriceResult r = engine.priceFromYield(b, d("2026-01-10"), bd("0.0825"));
        BigDecimal expected = BigDecimal.valueOf(100).divide(bd("1.0825").pow(3), new MathContext(40));
        Check.near(expected, r.cleanPrice(), "1e-10", "100 / (1+y)^3");
        Check.near("0", r.accruedInterest(), "1e-30", "zero coupon never accrues");
        Check.near("3", r.macaulayDuration(), "1e-10", "zero-coupon Macaulay duration = maturity");
    }

    @Test
    public void zeroYieldPricesAtUndiscountedCashFlows() {
        Bond b = bond("0.06", 2, "2025-03-01", "2030-03-01", DayCount.THIRTY_360);
        Check.near("130", engine.priceFromYield(b, d("2025-03-01"), BigDecimal.ZERO).cleanPrice(), "1e-10", "100 + 10*3");
    }

    @Test
    public void premiumRedemptionAddsDiscountedExtra() {
        Bond b = new Bond("R", BigDecimal.valueOf(100), bd("0.06"), 2, d("2025-03-01"), d("2030-03-01"), DayCount.THIRTY_360,
                BusinessDayConvention.NONE, HolidayCalendar.WEEKENDS_ONLY, BigDecimal.valueOf(102), false);
        Bond par = new Bond("P", BigDecimal.valueOf(100), bd("0.06"), 2, d("2025-03-01"), d("2030-03-01"), DayCount.THIRTY_360,
                BusinessDayConvention.NONE, HolidayCalendar.WEEKENDS_ONLY, BigDecimal.valueOf(100), false);
        BigDecimal extra = bd("2").divide(bd("1.03").pow(10), new MathContext(40));
        BigDecimal diff = engine.priceFromYield(b, d("2025-03-01"), bd("0.06")).cleanPrice()
                .subtract(engine.priceFromYield(par, d("2025-03-01"), bd("0.06")).cleanPrice());
        Check.near(extra, diff, "1e-10", "2 extra at maturity, discounted 10 half-years");
    }

    @Test
    public void faceAmountScalesLinearlyButPricesAreQuotedPer100() {
        Bond a = bond("0.07", 2, "2025-01-15", "2032-01-15", DayCount.THIRTY_360);
        Bond big = new Bond("B", BigDecimal.valueOf(1_000_000), a.couponRate(), 2, a.issueDate(), a.maturityDate(),
                a.dayCount(), a.bdc(), a.calendar(), a.redemptionPct(), false);
        PriceResult p1 = engine.priceFromYield(a, d("2026-02-20"), bd("0.081"));
        PriceResult p2 = engine.priceFromYield(big, d("2026-02-20"), bd("0.081"));
        Check.eq(p1.cleanPrice(), p2.cleanPrice(), "per-100 clean price independent of face");
        Check.eq(p1.accruedInterest(), p2.accruedInterest(), "per-100 accrued independent of face");
    }

    // ------------------------------------------------------------ invariants

    @Test
    public void accruedPlusCleanEqualsDirtyAndAccruedBoundedByCoupon() {
        for (BatchPricer.Request r : Main.randomRequests(300, 5)) {
            PriceResult p = engine.priceFromYield(r.bond(), r.settle(), r.yield());
            Check.near(p.dirtyPrice(), p.cleanPrice().add(p.accruedInterest()), "1e-11", "clean + accrued = dirty");
            Check.isTrue(p.accruedInterest().signum() >= 0, "accrued >= 0");
            BigDecimal maxCoupon = r.bond().couponRate().multiply(BigDecimal.valueOf(100)).multiply(bd("1.2")).divide(BigDecimal.valueOf(r.bond().frequency()), MathContext.DECIMAL64);
            Check.isTrue(p.accruedInterest().compareTo(maxCoupon.add(bd("0.01"))) <= 0, "accrued <= one period's coupon (+tolerance)");
        }
    }

    @Test
    public void priceStrictlyDecreasingAndConvexInYield() {
        Bond b = bond("0.0725", 2, "2022-05-20", "2036-05-20", DayCount.ACT_ACT_ICMA);
        LocalDate settle = d("2026-12-07");
        BigDecimal prev = null, prevSlope = null;
        for (int i = -20; i <= 300; i += 10) { // -2% .. 30% in 1% steps
            BigDecimal p = engine.priceFromYield(b, settle, BigDecimal.valueOf(i, 3)).cleanPrice();
            if (prev != null) {
                Check.isTrue(p.compareTo(prev) < 0, "price falls as yield rises at " + i);
                BigDecimal slope = p.subtract(prev);
                if (prevSlope != null) Check.isTrue(slope.compareTo(prevSlope) > 0, "convex (slope rising) at " + i);
                prevSlope = slope;
            }
            prev = p;
        }
    }

    @Test
    public void roundTripPriceYieldPrice() {
        List<BatchPricer.Request> reqs = Main.randomRequests(400, 99);
        for (BatchPricer.Request r : reqs) {
            PriceResult p = engine.priceFromYield(r.bond(), r.settle(), r.yield());
            BigDecimal y2 = engine.yieldFromCleanPrice(r.bond(), r.settle(), p.cleanPrice());
            Check.near(r.yield(), y2, "1e-10", "yield recovered for " + r.bond().id());
        }
    }

    @Test
    public void yieldSolverCoversNegativeAndExtremeYields() {
        Bond b = bond("0.02", 1, "2025-01-15", "2035-01-15", DayCount.ACT_ACT_ICMA);
        LocalDate s = d("2025-01-15");
        for (String y : new String[] {"-0.02", "-0.0001", "0.0", "0.0001", "0.45", "3.0"}) {
            PriceResult p = engine.priceFromYield(b, s, bd(y));
            Check.near(y, engine.yieldFromCleanPrice(b, s, p.cleanPrice()), "1e-9", "yield " + y);
        }
        Check.isTrue(engine.priceFromYield(b, s, bd("-0.01")).cleanPrice().compareTo(bd("100")) > 0, "negative yield above par for 2% coupon");
    }

    @Test
    public void riskMeasuresMatchFiniteDifferences() {
        for (String[] c : new String[][] {{"0.0925", "1", "ACT_365F"}, {"0.0718", "2", "THIRTY_360"}, {"0.11", "12", "THIRTY_E_360"},
                {"0.0", "1", "ACT_ACT_ISDA"}, {"0.05", "4", "ACT_360"}}) {
            Bond b = bond(c[0], Integer.parseInt(c[1]), "2024-02-29", "2034-02-28", DayCount.valueOf(c[2]));
            LocalDate s = d("2026-12-07");
            BigDecimal y = bd("0.0725"), h = bd("0.00001");
            PriceResult mid = engine.priceFromYield(b, s, y);
            BigDecimal up = engine.priceFromYield(b, s, y.add(h)).dirtyPrice();
            BigDecimal dn = engine.priceFromYield(b, s, y.subtract(h)).dirtyPrice();
            BigDecimal dp = up.subtract(dn).divide(h.multiply(BigDecimal.TWO), MathContext.DECIMAL128);
            BigDecimal modFd = dp.negate().divide(mid.dirtyPrice(), MathContext.DECIMAL128);
            Check.near(modFd, mid.modifiedDuration(), "1e-6", "modified duration " + c[2]);
            BigDecimal convFd = up.add(dn).subtract(mid.dirtyPrice().multiply(BigDecimal.TWO))
                    .divide(h.multiply(h).multiply(mid.dirtyPrice()), MathContext.DECIMAL128);
            Check.near(convFd, mid.convexity(), "1e-3", "convexity " + c[2]);
            Check.near(mid.modifiedDuration().multiply(mid.dirtyPrice()).multiply(bd("0.0001")), mid.dv01(), "1e-10", "dv01");
            Check.near(mid.macaulayDuration().divide(BigDecimal.ONE.add(y.divide(BigDecimal.valueOf(Integer.parseInt(c[1])), MathContext.DECIMAL128)), MathContext.DECIMAL128),
                    mid.modifiedDuration(), "1e-10", "ModD = MacD / (1 + y/f)");
            Check.near(mid.modifiedDuration().multiply(y).negate(), mid.yieldElasticity(), "1e-10", "elasticity of price wrt yield");
            Check.isTrue(mid.convexity().signum() > 0, "positive convexity");
        }
    }

    @Test
    public void cleanPriceIsContinuousAcrossACouponDate() {
        Bond b = bond("0.08", 2, "2020-06-30", "2035-06-30", DayCount.THIRTY_360);
        BigDecimal y = bd("0.08");
        BigDecimal before = engine.priceFromYield(b, d("2026-06-29"), y).cleanPrice();
        BigDecimal on = engine.priceFromYield(b, d("2026-06-30"), y).cleanPrice();
        BigDecimal after = engine.priceFromYield(b, d("2026-07-01"), y).cleanPrice();
        Check.isTrue(before.subtract(on).abs().compareTo(bd("0.02")) < 0, "no clean jump on coupon date (before)");
        Check.isTrue(on.subtract(after).abs().compareTo(bd("0.02")) < 0, "no clean jump on coupon date (after)");
        Check.near("0", engine.accruedInterestPer100(b, d("2026-06-30")), "1e-12", "accrued resets to zero on coupon date");
        Check.isTrue(engine.accruedInterestPer100(b, d("2026-06-29")).compareTo(bd("3.9")) > 0, "accrued almost a full coupon the day before");
    }

    @Test
    public void cashFlowsSumToCouponsPlusRedemption() {
        Bond b = bond("0.08", 2, "2020-06-30", "2030-06-30", DayCount.THIRTY_360);
        List<CashFlow> cfs = engine.cashFlows(b, d("2020-06-30"));
        BigDecimal sum = cfs.stream().map(CashFlow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Check.near("180", sum, "1e-25", "20 coupons of 4 + 100");
        Check.eq(21, cfs.size(), "20 coupons + principal");
        Check.eq(CashFlow.Type.PRINCIPAL, cfs.get(20).type(), "principal last");
        List<CashFlow> later = engine.cashFlows(b, d("2030-06-29"));
        Check.eq(2, later.size(), "final coupon + principal remain the day before maturity");
        List<CashFlow> onCoupon = engine.cashFlows(b, d("2025-06-30"));
        Check.isTrue(onCoupon.get(0).paymentDate().isAfter(d("2025-06-30")), "coupon dated on settlement belongs to the seller");
    }

    // ------------------------------------------------------------ market data (curve)

    @Test
    public void flatCurvePricesZeroCouponAsContinuousDiscount() {
        Bond b = new Bond("Z", BigDecimal.valueOf(100), BigDecimal.ZERO, 1, d("2026-01-12"), d("2028-01-12"), DayCount.ACT_365F,
                BusinessDayConvention.FOLLOWING, HolidayCalendar.WEEKENDS_ONLY, BigDecimal.valueOf(100), false);
        YieldCurve flat = new YieldCurve(List.of(bd("1")), List.of(bd("0.05")));
        PriceResult r = engine.priceFromCurve(b, d("2026-01-12"), flat, BigDecimal.ZERO);
        // 2026-01-12 -> 2028-01-12 is 730 days (2028-01-12 is a Wednesday, so FOLLOWING does not move it)
        BigDecimal t = bd("730").divide(bd("365"), BigMath.MC);
        BigDecimal expected = BigMath.exp(bd("0.05").multiply(t).negate()).multiply(bd("100"));
        Check.near(expected, r.cleanPrice(), "1e-10", "100 * exp(-r t)");
        BigDecimal wider = engine.priceFromCurve(b, d("2026-01-12"), flat, bd("100")).cleanPrice();
        Check.isTrue(wider.compareTo(r.cleanPrice()) < 0, "positive spread lowers price");
    }

    @Test
    public void curveInterpolationAndExtrapolation() {
        YieldCurve c = new YieldCurve(List.of(bd("1"), bd("3")), List.of(bd("0.04"), bd("0.06")));
        Check.near("0.04", c.zero(bd("0.1")), "1e-30", "flat left");
        Check.near("0.05", c.zero(bd("2")), "1e-30", "linear middle");
        Check.near("0.06", c.zero(bd("10")), "1e-30", "flat right");
        Check.rejects(() -> new YieldCurve(List.of(bd("2"), bd("1")), List.of(bd("0.04"), bd("0.06"))), "non-increasing tenors");
        Check.rejects(() -> new YieldCurve(List.of(), List.of()), "empty curve");
    }

    // ------------------------------------------------------------ determinism and concurrency

    @Test
    public void parallelBatchIsBitIdenticalToSequential() {
        List<BatchPricer.Request> reqs = Main.randomRequests(600, 2024);
        BatchPricer bp = new BatchPricer(new PricingEngine());
        List<PriceResult> seq = bp.price(reqs, false);
        List<PriceResult> par = new BatchPricer(new PricingEngine()).price(reqs, true);
        Check.eq(seq, par, "parallel == sequential (records compare every field)");
        Check.eq(seq, new BatchPricer(new PricingEngine()).price(reqs, false), "repeat run identical");
    }

    @Test
    public void concurrentSharedEngineGivesSameAnswers() throws Exception {
        List<BatchPricer.Request> reqs = Main.randomRequests(200, 7);
        PricingEngine shared = new PricingEngine();
        List<PriceResult> expected = new BatchPricer(new PricingEngine()).price(reqs, false);
        List<Thread> ts = new ArrayList<>();
        List<Throwable> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < 8; t++) {
            Thread th = new Thread(() -> {
                try {
                    List<PriceResult> got = new BatchPricer(shared).price(reqs, false);
                    if (!got.equals(expected)) errors.add(new AssertionError("divergent results"));
                } catch (Throwable e) {
                    errors.add(e);
                }
            });
            ts.add(th);
            th.start();
        }
        for (Thread th : ts) th.join();
        Check.isTrue(errors.isEmpty(), "no divergence under 8 concurrent threads: " + errors);
    }

    // ------------------------------------------------------------ adversarial / edge inputs

    @Test
    public void badSettlementsAndInputsRejected() {
        Bond b = bond("0.07", 2, "2025-01-15", "2030-01-15", DayCount.THIRTY_360);
        Check.rejects(() -> engine.priceFromYield(b, d("2025-01-14"), bd("0.07")), "settle before issue");
        Check.rejects(() -> engine.priceFromYield(b, d("2030-01-15"), bd("0.07")), "settle on maturity");
        Check.rejects(() -> engine.priceFromYield(b, d("2031-01-15"), bd("0.07")), "settle after maturity");
        Check.rejects(() -> engine.priceFromYield(b, d("2026-01-15"), bd("-2.0")), "yield <= -f*100%");
        Check.rejects(() -> engine.yieldFromCleanPrice(b, d("2026-01-15"), bd("0")), "zero price");
        Check.rejects(() -> engine.yieldFromCleanPrice(b, d("2026-01-15"), bd("-5")), "negative price");
        Check.rejects(() -> engine.yieldFromCleanPrice(b, d("2026-01-15"), bd("1000000000")), "price above any yield > -50%");
    }

    @Test
    public void veryLongAndVeryShortBondsPrice() {
        Bond longBond = bond("0.07", 12, "2026-01-01", "2125-01-01", DayCount.THIRTY_E_360);
        PriceResult lp = engine.priceFromYield(longBond, d("2026-12-07"), bd("0.07"));
        Check.isTrue(lp.cleanPrice().compareTo(bd("98")) > 0 && lp.cleanPrice().compareTo(bd("102")) < 0, "99y monthly near par");
        Bond shortBond = bond("0.07", 2, "2026-11-30", "2026-12-08", DayCount.ACT_ACT_ICMA);
        PriceResult sp = engine.priceFromYield(shortBond, d("2026-12-07"), bd("0.07"));
        Check.isTrue(sp.dirtyPrice().compareTo(bd("100")) > 0, "one day to maturity: dirty ~ 100 + tiny coupon");
        Check.near("100", sp.dirtyPrice(), "0.5", "dirty close to redemption");
    }

    @Test
    public void bondRecordsAreValueObjectsSoCacheKeysAreStable() {
        Bond a = bond("0.07", 2, "2025-01-15", "2030-01-15", DayCount.THIRTY_360);
        Bond b = bond("0.07", 2, "2025-01-15", "2030-01-15", DayCount.THIRTY_360);
        Check.eq(a, b, "equal term sheets are equal");
        Check.eq(a.hashCode(), b.hashCode(), "equal hash");
        Check.eq(engine.schedule(a), engine.schedule(b), "same cached schedule");
    }
}

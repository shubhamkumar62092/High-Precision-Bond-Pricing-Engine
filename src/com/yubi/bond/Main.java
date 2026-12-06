package com.yubi.bond;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Entry point: `demo [dataDir] [outDir]`, `serve [port]`, `bench [n]`. */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        String cmd = args.length > 0 ? args[0] : "demo";
        switch (cmd) {
            case "demo" -> demo(Path.of(args.length > 1 ? args[1] : "data"), Path.of(args.length > 2 ? args[2] : "out"));
            case "serve" -> {
                ApiServer s = new ApiServer(args.length > 1 ? Integer.parseInt(args[1]) : 8080);
                s.start();
                System.out.println("Bond pricing API listening on :" + s.port());
            }
            case "bench" -> benchmark(args.length > 1 ? Integer.parseInt(args[1]) : 20_000);
            default -> {
                System.err.println("usage: demo [dataDir] [outDir] | serve [port] | bench [n]");
                System.exit(2);
            }
        }
    }

    // ------------------------------------------------------------------ demo

    static void demo(Path data, Path out) throws IOException {
        PricingEngine engine = new PricingEngine();
        Map<String, Bond> bonds = new LinkedHashMap<>();
        for (String[] r : csv(data.resolve("bonds.csv"))) {
            Bond b = new Bond(r[0], new BigDecimal(r[1]), new BigDecimal(r[2]), Integer.parseInt(r[3]),
                    LocalDate.parse(r[4]), LocalDate.parse(r[5]), DayCount.valueOf(r[6]),
                    BusinessDayConvention.valueOf(r[7]), HolidayCalendar.WEEKENDS_ONLY, new BigDecimal(r[9]),
                    Boolean.parseBoolean(r[8]));
            bonds.put(b.id(), b);
        }
        List<BigDecimal> t = new ArrayList<>(), z = new ArrayList<>();
        for (String[] r : csv(data.resolve("curve.csv"))) {
            t.add(new BigDecimal(r[0]));
            z.add(new BigDecimal(r[1]));
        }
        YieldCurve curve = new YieldCurve(t, z);

        Files.createDirectories(out);
        StringBuilder csvOut = new StringBuilder(
                "id,settle,market_clean,ytm_pct,accrued,dirty,macaulay,modified,convexity,dv01,yield_elasticity,curve_clean,rich_cheap\n");
        System.out.println("=== 1. Market quotes -> yield and risk (settlement per quotes.csv) ===");
        System.out.printf("%-18s %9s %9s %8s %9s %8s %9s %9s%n", "bond", "clean", "YTM %", "accrued", "ModDur", "Convex", "DV01", "Curve-Mkt");
        Map<String, Double> curveClean = new LinkedHashMap<>();
        for (String[] q : csv(data.resolve("quotes.csv"))) {
            Bond b = bonds.get(q[0]);
            LocalDate settle = LocalDate.parse(q[1]);
            BigDecimal clean = new BigDecimal(q[2]);
            BigDecimal y = engine.yieldFromCleanPrice(b, settle, clean);
            PriceResult r = engine.priceFromYield(b, settle, y);
            PriceResult c = engine.priceFromCurve(b, settle, curve, BigDecimal.ZERO);
            BigDecimal rich = c.cleanPrice().subtract(clean);
            curveClean.put(b.id(), c.cleanPrice().doubleValue());
            System.out.printf("%-18s %9.4f %9.4f %8.4f %9.4f %8.3f %9.5f %9.4f%n", b.id(), clean, y.movePointRight(2),
                    r.accruedInterest(), r.modifiedDuration(), r.convexity(), r.dv01(), rich);
            csvOut.append(String.join(",", b.id(), settle.toString(), clean.toPlainString(),
                    y.movePointRight(2).setScale(8, RoundingMode.HALF_EVEN).toPlainString(),
                    r.accruedInterest().toPlainString(), r.dirtyPrice().toPlainString(),
                    r.macaulayDuration().toPlainString(), r.modifiedDuration().toPlainString(),
                    r.convexity().toPlainString(), r.dv01().toPlainString(), r.yieldElasticity().toPlainString(),
                    c.cleanPrice().toPlainString(), rich.toPlainString())).append('\n');
        }
        Files.writeString(out.resolve("results.csv"), csvOut.toString());

        Bond sample = bonds.get("STUB-2032");
        System.out.println("\n=== 2. Cash-flow schedule: STUB-2032 at issue (short front stub, EOM roll, 30/360, modified-following) ===");
        for (CashFlow c : engine.cashFlows(sample, sample.issueDate()))
            System.out.printf("  %s  %-9s %12s%n", c.paymentDate(), c.type(), c.amount().setScale(6, RoundingMode.HALF_EVEN));

        System.out.println("\n=== 3. Price elasticity of demand (log-log OLS on observed price/quantity) ===");
        Map<String, List<double[]>> obs = new LinkedHashMap<>();
        for (String[] r : csv(data.resolve("demand_observations.csv")))
            obs.computeIfAbsent(r[0], k -> new ArrayList<>()).add(new double[] {Double.parseDouble(r[1]), Double.parseDouble(r[2])});
        for (var e : obs.entrySet()) {
            double[] p = e.getValue().stream().mapToDouble(a -> a[0]).toArray();
            double[] q = e.getValue().stream().mapToDouble(a -> a[1]).toArray();
            Elasticity.Estimate est = Elasticity.fitLogLog(p, q);
            double cost = curveClean.get(e.getKey());
            double opt = Elasticity.optimalPrice(cost, est.elasticity());
            System.out.printf("  %-14s e = %7.3f  95%% CI [%6.3f, %6.3f]  R2 = %.3f  n = %d  -> %s%n", e.getKey(),
                    est.elasticity(), est.ciLow(), est.ciHigh(), est.r2(), est.n(),
                    Double.isNaN(opt) ? "inelastic: no finite revenue-max markup, quote wider"
                            : String.format("elastic: profit-max quote %.4f vs curve fair value %.4f", opt, cost));
        }

        System.out.println("\n=== 4. Throughput / latency / determinism ===");
        benchmark(5_000);
        System.out.println("\nWrote " + out.resolve("results.csv"));
    }

    // ------------------------------------------------------------------ benchmark

    static void benchmark(int n) {
        PricingEngine engine = new PricingEngine();
        BatchPricer pricer = new BatchPricer(engine);
        List<BatchPricer.Request> reqs = randomRequests(n, 42);

        for (int i = 0; i < Math.min(n, 1500); i++) pricer.one(reqs.get(i)); // JIT warm-up
        PricingEngine cold = new PricingEngine();
        BatchPricer coldPricer = new BatchPricer(cold);

        long t0 = System.nanoTime();
        List<PriceResult> seqCold = coldPricer.price(reqs, false);
        double seqColdS = (System.nanoTime() - t0) / 1e9;

        long[] lat = new long[n];
        t0 = System.nanoTime();
        List<PriceResult> seq = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            long s = System.nanoTime();
            seq.add(coldPricer.one(reqs.get(i)));
            lat[i] = System.nanoTime() - s;
        }
        double seqS = (System.nanoTime() - t0) / 1e9;
        Arrays.sort(lat);

        t0 = System.nanoTime();
        List<PriceResult> par = coldPricer.price(reqs, true);
        double parS = (System.nanoTime() - t0) / 1e9;

        // round-trip: price(yield) -> yield(price) must recover the input yield
        BigDecimal worst = BigDecimal.ZERO;
        int checks = Math.min(n, 2000);
        for (int i = 0; i < checks; i++) {
            BatchPricer.Request r = reqs.get(i);
            BigDecimal y2 = engine.yieldFromCleanPrice(r.bond(), r.settle(), seq.get(i).cleanPrice());
            worst = worst.max(y2.subtract(r.yield()).abs());
        }

        String h1 = digest(seqCold), h2 = digest(seq), h3 = digest(par);
        System.out.printf("  bonds priced (random, seed 42)  : %d  | cores: %d%n", n, Runtime.getRuntime().availableProcessors());
        System.out.printf("  sequential, cold schedule cache : %,.0f prices/s%n", n / seqColdS);
        System.out.printf("  sequential, warm cache          : %,.0f prices/s  (p50 %.1f us, p99 %.1f us, max %.1f us)%n",
                n / seqS, lat[n / 2] / 1e3, lat[(int) (n * 0.99)] / 1e3, lat[n - 1] / 1e3);
        System.out.printf("  parallel (%d cores), warm cache  : %,.0f prices/s  (%.1fx)%n",
                Runtime.getRuntime().availableProcessors(), n / parS, seqS / parS);
        System.out.printf("  price->yield round trip, worst |dy| over %d bonds: %s%n", checks, worst.round(new java.math.MathContext(3)));
        System.out.printf("  determinism: sha256 cold-seq=%s...%n               warm-seq=%s...%n               parallel=%s...  -> %s%n",
                h1.substring(0, 16), h2.substring(0, 16), h3.substring(0, 16),
                h1.equals(h2) && h2.equals(h3) ? "IDENTICAL" : "MISMATCH");
        if (!(h1.equals(h2) && h2.equals(h3))) System.exit(1);
    }

    static List<BatchPricer.Request> randomRequests(int n, long seed) {
        Random rnd = new Random(seed);
        LocalDate settle = LocalDate.parse("2026-12-07");
        int[] freqs = {1, 2, 4, 12};
        DayCount[] dcs = DayCount.values();
        BusinessDayConvention[] bdcs = BusinessDayConvention.values();
        List<BatchPricer.Request> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            LocalDate issue = settle.minusDays(30 + rnd.nextInt(2000));
            LocalDate mat = settle.plusDays(200 + rnd.nextInt(10_750));
            Bond b = new Bond("R" + i, BigDecimal.valueOf(100), BigDecimal.valueOf(rnd.nextInt(1200), 4),
                    freqs[rnd.nextInt(freqs.length)], issue, mat, dcs[rnd.nextInt(dcs.length)],
                    bdcs[rnd.nextInt(bdcs.length)], HolidayCalendar.WEEKENDS_ONLY, BigDecimal.valueOf(100), rnd.nextBoolean());
            out.add(new BatchPricer.Request(b, settle, BigDecimal.valueOf(100 + rnd.nextInt(1400), 4), null));
        }
        return out;
    }

    private static String digest(List<PriceResult> rs) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (PriceResult r : rs) md.update(r.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String[]> csv(Path p) throws IOException {
        List<String> lines = Files.readAllLines(p);
        List<String[]> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) if (!lines.get(i).isBlank()) rows.add(lines.get(i).trim().split(","));
        return rows;
    }
}

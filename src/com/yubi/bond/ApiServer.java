package com.yubi.bond;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * REST API on the JDK's built-in HTTP server (no framework dependency; handlers are thin and map 1:1 to
 * Spring @RestController methods if a framework is wanted).
 *
 *   GET  /health
 *   POST /price      {bond, settle, yield | cleanPrice}
 *   POST /cashflows  {bond, settle}
 *   POST /batch      {requests:[{bond, settle, yield | cleanPrice}, ...]}
 *   POST /elasticity {prices:[...], quantities:[...], unitCost?}
 */
public final class ApiServer {
    private static final int MAX_BODY = 1 << 20;
    private static final int MAX_BATCH = 10_000;

    private final PricingEngine engine = new PricingEngine();
    private final BatchPricer batch = new BatchPricer(engine);
    private final HttpServer server;

    public ApiServer(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/health", ex -> handle(ex, "GET", b -> Map.of("status", "ok")));
        server.createContext("/price", ex -> handle(ex, "POST", this::price));
        server.createContext("/cashflows", ex -> handle(ex, "POST", this::cashflows));
        server.createContext("/batch", ex -> handle(ex, "POST", this::batchPrice));
        server.createContext("/elasticity", ex -> handle(ex, "POST", this::elasticity));
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    // ------------------------------------------------------------ handlers

    private Object price(Object body) {
        return resultJson(batch.one(request(obj(body))));
    }

    private Object cashflows(Object body) {
        Map<String, Object> m = obj(body);
        List<Object> out = new ArrayList<>();
        for (CashFlow c : engine.cashFlows(bond(obj(m.get("bond"))), date(m, "settle"))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", c.paymentDate().toString());
            row.put("type", c.type().name());
            row.put("amount", c.amount().setScale(10, java.math.RoundingMode.HALF_EVEN));
            out.add(row);
        }
        return Map.of("cashFlows", out);
    }

    private Object batchPrice(Object body) {
        Object raw = obj(body).get("requests");
        if (!(raw instanceof List<?> l)) throw new IllegalArgumentException("requests must be an array");
        if (l.size() > MAX_BATCH) throw new IllegalArgumentException("batch limited to " + MAX_BATCH);
        List<BatchPricer.Request> reqs = new ArrayList<>();
        for (Object o : l) reqs.add(request(obj(o)));
        List<Object> out = new ArrayList<>();
        for (PriceResult r : batch.price(reqs, true)) out.add(resultJson(r));
        return Map.of("results", out);
    }

    private Object elasticity(Object body) {
        Map<String, Object> m = obj(body);
        double[] p = doubles(m.get("prices")), q = doubles(m.get("quantities"));
        Elasticity.Estimate e = Elasticity.fitLogLog(p, q);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("elasticity", e.elasticity());
        out.put("stdError", e.stdError());
        out.put("ci95Low", e.ciLow());
        out.put("ci95High", e.ciHigh());
        out.put("r2", e.r2());
        out.put("n", e.n());
        if (m.get("unitCost") instanceof BigDecimal c) {
            double opt = Elasticity.optimalPrice(c.doubleValue(), e.elasticity());
            out.put("optimalPrice", Double.isNaN(opt) ? null : opt);
        }
        return out;
    }

    // ------------------------------------------------------------ mapping

    private static BatchPricer.Request request(Map<String, Object> m) {
        Bond b = bond(obj(m.get("bond")));
        LocalDate settle = date(m, "settle");
        BigDecimal y = m.get("yield") == null ? null : num(m, "yield");
        BigDecimal px = m.get("cleanPrice") == null ? null : num(m, "cleanPrice");
        if ((y == null) == (px == null)) throw new IllegalArgumentException("provide exactly one of yield or cleanPrice");
        return new BatchPricer.Request(b, settle, y, px);
    }

    static Bond bond(Map<String, Object> m) {
        Set<LocalDate> hol = new HashSet<>();
        if (m.get("holidays") instanceof List<?> hs) for (Object h : hs) hol.add(LocalDate.parse(String.valueOf(h)));
        return new Bond(
                str(m, "id", "BOND"),
                m.get("face") == null ? BigDecimal.valueOf(100) : num(m, "face"),
                num(m, "couponRate"),
                num(m, "frequency").intValueExact(),
                date(m, "issueDate"),
                date(m, "maturityDate"),
                DayCount.valueOf(str(m, "dayCount", "THIRTY_360")),
                BusinessDayConvention.valueOf(str(m, "businessDayConvention", "MODIFIED_FOLLOWING")),
                new HolidayCalendar(hol),
                m.get("redemptionPct") == null ? BigDecimal.valueOf(100) : num(m, "redemptionPct"),
                Boolean.TRUE.equals(m.get("endOfMonth")));
    }

    private static Map<String, Object> resultJson(PriceResult r) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("yield", r.yield());
        o.put("cleanPrice", r.cleanPrice());
        o.put("dirtyPrice", r.dirtyPrice());
        o.put("accruedInterest", r.accruedInterest());
        o.put("macaulayDuration", r.macaulayDuration());
        o.put("modifiedDuration", r.modifiedDuration());
        o.put("convexity", r.convexity());
        o.put("dv01", r.dv01());
        o.put("yieldElasticity", r.yieldElasticity());
        o.put("nextCouponDate", r.nextCouponDate().toString());
        return o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> obj(Object o) {
        if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
        throw new IllegalArgumentException("expected a JSON object");
    }

    private static BigDecimal num(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v instanceof BigDecimal b) return b;
        if (v instanceof String s) {
            try {
                return new BigDecimal(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(k + " is not a number");
            }
        }
        throw new IllegalArgumentException("missing or invalid number: " + k);
    }

    private static String str(Map<String, Object> m, String k, String def) {
        Object v = m.get(k);
        if (v == null) {
            if (def == null) throw new IllegalArgumentException("missing field: " + k);
            return def;
        }
        return String.valueOf(v);
    }

    private static LocalDate date(Map<String, Object> m, String k) {
        try {
            return LocalDate.parse(str(m, k, null));
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException(k + " must be YYYY-MM-DD");
        }
    }

    private static double[] doubles(Object o) {
        if (!(o instanceof List<?> l)) throw new IllegalArgumentException("expected an array of numbers");
        double[] d = new double[l.size()];
        for (int i = 0; i < d.length; i++) {
            if (!(l.get(i) instanceof BigDecimal b)) throw new IllegalArgumentException("non-numeric array entry");
            d[i] = b.doubleValue();
        }
        return d;
    }

    // ------------------------------------------------------------ plumbing

    private interface Fn {
        Object apply(Object body) throws Exception;
    }

    private static void handle(HttpExchange ex, String method, Fn fn) throws IOException {
        int code = 200;
        Object resp;
        try {
            if (!method.equals(ex.getRequestMethod())) {
                code = 405;
                resp = Map.of("error", "method not allowed");
            } else {
                Object body = null;
                if (method.equals("POST")) body = Json.parse(readBody(ex.getRequestBody()));
                resp = fn.apply(body);
            }
        } catch (IllegalArgumentException | ArithmeticException | java.time.DateTimeException e) {
            code = 400;
            resp = Map.of("error", String.valueOf(e.getMessage()));
        } catch (Exception e) {
            code = 500;
            resp = Map.of("error", "internal error");
        }
        byte[] out = Json.write(resp).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(code, out.length);
        try (var os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    private static String readBody(InputStream in) throws IOException {
        byte[] buf = in.readNBytes(MAX_BODY + 1);
        if (buf.length > MAX_BODY) throw new IllegalArgumentException("request body too large");
        return new String(buf, StandardCharsets.UTF_8);
    }
}

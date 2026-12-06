package com.yubi.bond;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

/** Order-preserving batch pricing. Parallel and sequential results are bit-identical (pure functions). */
public final class BatchPricer {
    public record Request(Bond bond, LocalDate settle, BigDecimal yield, BigDecimal cleanPrice) {}

    private final PricingEngine engine;

    public BatchPricer(PricingEngine engine) {
        this.engine = engine;
    }

    public PriceResult one(Request r) {
        BigDecimal y = r.yield() != null ? r.yield() : engine.yieldFromCleanPrice(r.bond(), r.settle(), r.cleanPrice());
        return engine.priceFromYield(r.bond(), r.settle(), y);
    }

    public List<PriceResult> price(List<Request> reqs, boolean parallel) {
        IntStream s = IntStream.range(0, reqs.size());
        if (parallel) s = s.parallel();
        PriceResult[] out = new PriceResult[reqs.size()];
        s.forEach(i -> out[i] = one(reqs.get(i)));
        return List.of(out);
    }
}

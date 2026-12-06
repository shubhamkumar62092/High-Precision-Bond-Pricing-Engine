# Yubi Challenge – Problem 1: High-Precision Bond Pricing Engine

Deterministic bond pricing in **Java 21, JDK only (zero third-party dependencies)** – so there is nothing to pin or download except the JDK.

## Run (one command, about 20 seconds)

```bash
make run
```

Compiles everything, then prices the bonds in `data/` from market quotes, prints yields/risk, a cash-flow schedule with a stub period, demand-elasticity estimates and a throughput/determinism benchmark; writes `out/results.csv`.

| Command | What it does |
|---|---|
| `make run` | build + end-to-end demo on `data/` |
| `make test` | build + 40 unit / invariant / API tests |
| `make serve` | REST API on :8080 |
| `docker build -t bond . && docker run --rm bond` | same demo in a container |

Requirements: JDK 21 and `make` (the Makefile only calls `scripts/build.sh`, which is plain `javac`).

## Layout

```
src/com/yubi/bond/   BigMath, DayCount, BusinessDayConvention, HolidayCalendar, Bond, Schedule,
                     PricingEngine, YieldCurve, Elasticity, BatchPricer, Json, ApiServer, Main
tests/com/yubi/bond/ DayCountTest, ScheduleTest, PricingTest, ElasticityTest, JsonApiTest, TestRunner
data/                bonds.csv, quotes.csv, curve.csv, demand_observations.csv
```

## Execution flow

term sheet -> `Schedule.generate` (backward from maturity, EOM, stub, pay-date adjustment; cached) -> find current period -> `n0`, accrued -> `pv(y)` (one exp + one ln, then iterative discounting) -> bracketed Newton for yield / analytic duration & convexity -> `PriceResult`.

## Conventions and assumptions

- Prices per 100 face; yields are decimals (0.0725 = 7.25%), compounded at coupon frequency (street convention).
- A cash flow dated on the settlement date belongs to the seller (no ex-coupon period modelled).
- Accrual periods use unadjusted dates; payment dates are business-day adjusted. Coupon cash amounts are not rounded to currency units.
- "Price elasticity of demand" is interpreted two ways: price-vs-yield elasticity (`yieldElasticity = -ModDur x y`) and demand-vs-price elasticity fitted from observed (price, quantity) pairs by log-log OLS.
- Not modelled: amortisation, call/put options, floating coupons, irregular last coupons, ex-dividend/record dates.

## REST examples

```bash
make serve &
curl -s localhost:8080/price -d '{"bond":{"id":"X","couponRate":0.08,"frequency":2,"issueDate":"2020-06-30",
  "maturityDate":"2030-06-30","dayCount":"THIRTY_360"},"settle":"2020-06-30","yield":0.10}'
```

Bond fields: `id, face (100), couponRate, frequency (1|2|4|12), issueDate, maturityDate, dayCount, businessDayConvention (MODIFIED_FOLLOWING), holidays [dates], redemptionPct (100), endOfMonth (false)`. Provide exactly one of `yield` / `cleanPrice`. Endpoints: `/price /cashflows /batch /elasticity /health`.

See `SUBMISSION.md` for the write-up.

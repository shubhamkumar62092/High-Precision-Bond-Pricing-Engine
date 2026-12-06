# Problem 1 – High-Precision Bond Pricing Engine

**Candidate Name:** shubham kumar
**Institution & Roll Identifier:** VIT BHOPAL UNIVERSITY
**GitHub Repository Link:** https://github.com/shubhamkumar62092/High-Precision-Bond-Pricing-Engine
**Target Commit Hash:** 

## 1. Problem Definition
Price fixed-rate and zero-coupon bonds deterministically from term sheets (day-count, frequency, business-day rule, EOM, stubs, redemption) and market data (quotes, zero curve). Produce clean/dirty price, accrued, yield, duration, convexity, DV01, plus price elasticity: of price to yield (duration-based) and of *demand* to price (estimated from observed price/quantity).

## 2. Solution Approach with Use Case
1. Trader supplies a term sheet and a settlement date, plus a yield *or* a clean-price quote (CLI, CSV or REST).
2. Engine builds and caches the coupon schedule, finds the period containing settlement, and prices/solves.
3. Output: yield or price, accrued, durations, convexity, DV01, curve-implied value and rich/cheap versus the quote.
4. Demand observations give an elasticity estimate with 95% CI and a profit-maximising quote.

Trade-offs: **BigDecimal (40 digits) over double** – exact decimal parity and cross-machine determinism, at a throughput cost (no double-precision baseline measured). **Street-convention compounding** – the market standard, but one-coupon-left bonds use compound, not simple, yield. **JDK-only (no Spring)** – zero dependency risk; handlers map 1:1 to `@RestController`s.

## 3. User Interface
`make run` CLI report (tables + `out/results.csv`); REST API: `/price`, `/cashflows`, `/batch`, `/elasticity`, `/health`. No GUI.

## 4. System Architecture & Technical Approach
Dirty(y) = Σ CFⱼ·v^(n₀+j), v = 1/(1+y/f). n₀ = yf(settle, period end)/yf(regular period): uniform across day-counts and stubs. Accrued = face·rate·yf(start, settle). Clean = dirty − accrued. Coupon per period = face·rate·yf(period), so ACT/360 coupons vary and stubs pro-rate.

- **Fractional powers:** `BigMath` implements exp (argument reduction + Taylor) and ln (Halley, seeded by `StrictMath`), so no `Math.pow` rounding differences.
- **Yield solver:** price is strictly decreasing and convex in y, so bracketed Newton (bisection fallback) always converges; analytic derivative.
- **Analytics:** Macaulay, modified, convexity computed from the same pass (Σ CF·n·vⁿ, Σ CF·n(n+1)·vⁿ).
- **Day-counts:** ACT/360, ACT/365F, ACT/ACT ISDA & ICMA, 30/360 US (Feb-EOM rules), 30E/360.
- **Schedule:** generated backwards from maturity (no day-of-month drift), EOM roll, short front stub, payment dates adjusted (following / modified following / preceding, holiday calendars).
- **Curve:** continuous zero curve, linear interpolation, flat extrapolation, parallel bp spread.
- **Demand elasticity:** constant-elasticity model ln Q = a + e·ln P, OLS, t-based CI; p* = c·e/(1+e) when e < −1, else "no finite optimum".
- **Concurrency:** immutable records, pure functions, `ConcurrentHashMap` schedule cache, virtual-thread HTTP executor.

## 5. Invariants, Concurrency & Edge Conditions
Invariants (40 tests, `make test`): par bond prices at 100 at coupon yield (f = 1,2,4,12); textbook value 87.5378 and exact closed-form parity to 1e-11; clean + accrued = dirty; accrued ≥ 0 and ≤ one coupon; strictly decreasing, convex price–yield; price→yield→price round trip < 1e-10; duration/convexity match finite differences; clean price continuous across coupon dates; parallel == sequential bit-for-bit; 8 threads on a shared engine agree.
Edge cases: settle before issue / on or after maturity; yields ≤ −f·100%; negative yields; zero price; unreachable prices; 99-year monthly bond; one-day-to-maturity; Feb-29 / month-end schedules; weekend/holiday rolls; malformed JSON, nesting bombs, oversize bodies, wrong HTTP methods.

## 6. Empirical Benchmarks
Environment: OpenJDK 21, 2 vCPU container. Data: 20,000 random bonds (seed 42; all day-counts, frequencies, 0.5–30y, 0–12% coupons).

| Mode | Throughput | Latency |
|---|---|---|
| Sequential, cold cache | 2.8k prices/s | – |
| Sequential, warm | 4.2k/s | p50 140 µs, p99 1.1 ms |
| Parallel (2 cores) | 9.4k/s | 2.2× |

Worst yield round-trip error 7.9e-15. SHA-256 of all outputs identical across cold, warm and parallel runs. Elasticity demo: true −45 recovered as −44.3 [−46.0, −42.6]; CI coverage test 200 trials ≥ 91%.

## 7. Trade-Offs & Scalability Limits
Precision over speed. At 10× load the bottleneck is 40-digit exp/ln (about 2 per price, ~8 per yield solve) and schedule-cache memory. Remediation: double-precision screening pass with BigDecimal only for final quotes; precomputed discount-factor grids per (f, y); LRU cache; shard bonds by ID across stateless nodes.

## 8. AI Assistance Audit Log
Tool: Claude (Anthropic) for scaffolding, code and tests; I reviewed and ran everything.
1. **Elasticity demo was nonsense:** the first sample data (true e = −2.4, 4% price range, 6% noise) gave R² = 0.07 and a "profit-max price" of 2.7× fair value. Diagnosis: too little log-price variation versus noise, and bond-market elasticities are tens, not units. Fixed the data and added a 200-trial CI-coverage test.
2. **Wrong test, correct engine:** a 30/360 test expected 1 day for 30th→31st; the NASD rule sets d2 = 30 when d1 ≥ 30, giving 0. I corrected the test and added the 29th→31st case.
3. **Over-computation:** `ln` used three Halley iterations (four `exp` per price); one suffices from a 1e-16 seed (cubic convergence). With 50→40 digits, warm throughput rose 3.1k→4.4k/s.

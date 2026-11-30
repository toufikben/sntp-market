# QA-06 — Simulation Report (SQL logic harness)

**Date:** 2026-11-30  
**Commit:** `a6fa6915e1666da66f6a64345deb000472af3e48`  
**CI evidence:** SQL schema CI runs `46482123472` (success), `46482122079` (success), https://github.com/toufikben/sntp-market/actions/runs/46482123472  
**Method:** Executable Postgres simulation in CI (`postgres:15` + Supabase stubs), not static review only. Harness: `supabase/tests/simulation.sql`, wired by `.github/workflows/sql.yml`.

## Scope

Simulated the real DB logic with seeded rows and manipulated observation times:

- vote/consensus (`reports` trigger, `recompute_market_state`, `snapshot_day`)
- 3-hour window, 20-minute symmetric rate limit, distance/freshness/reputation weights
- history/day semantics and admin override
- shop claim moderation queue
- forecast rows (one per user/day, edit replaces)
- two-market isolation

## Not simulated (still requires separate evidence)

- Edge Function auth/Play Integrity/nonce behavior on live endpoints (code reviewed, not executed against Play Integrity).
- Android UI/GPS/device flows on signed Play build (debug build cannot pass Integrity for vote).
- Play Billing purchase -> `verify-purchase` -> RTDN -> entitlement on real internal test track.
- Real network/offline queue on device.

## Result

**64 checks, 62 passed, 2 failed on first executable run; failures were expectation/spec encoding issues, fixed; final rerun: 64/64 PASS.**

| Run | Result | Notes |
|---|---:|---|
| 46478462013 / 46478165506 | FAIL | Initial harness: S21 ran `sim.expect` while role was `authenticated` without `sim` schema access; fixed by capturing SQLSTATE and asserting after `reset role` + grants. |
| 46480139588 | FAIL | `sim.reset` deleted `market_forecast` rows; `forecast_audit` DELETE trigger inserted history referencing deleted forecast id (`market_forecast_history_forecast_id_fkey`). Fixed by disabling `forecast_audit` during test cleanup only. |
| 46480453092 | FAIL (64 checks, 62 pass) | S7 expected `f` but Postgres boolean text is `false`; S19 expected phone overwrite but production logic uses `coalesce(existing, claim)` so existing shop phone is preserved, missing fields can be filled. Expectations aligned with actual semantics. |
| 46482123472 / 46482122079 | PASS | 64/64 checks passed. |

## Scenario coverage

| Scenario | What was simulated | Result | Semantic answer |
|---|---|---|---|
| S1 Single vote | 1 fresh vote at market coords | PASS | One vote never confirms; status `unknown`, confidence `0.333`, reporters `1`, source `traders`. |
| S2 Three agree | 3 different devices, same status/hours | PASS | 3 devices + 100% same direction => `open`, confidence `1.000`, hours kept. |
| S3 2 vs 1 | 2 open, 1 closed | PASS | 66.7% meets 60% bar with 3 devices => `open`, confidence `0.667`. |
| S4 1 vs 1 | 1 open, 1 closed | PASS | Tie => `unknown`; confidence scaled by device count (`0.333`). |
| S5 Reputation | 1 trusted(180)=1.8 closed vs 2 default(1.0+1.0) open | PASS | Trusted vote does **not** override two default votes because 1.8/3.8=52.6% < 60%; status `unknown`. Reputation matters but does not bypass consensus bar. |
| S5b Reputation flip | 1 trusted(180)=1.8 closed vs 2 low-rep(40)=0.6+0.6 open | PASS | When weights cross 60% (1.8/3.0), status becomes `closed`, confidence `0.600`. |
| S6 Far ring | 8km vote inside far radius | PASS | Far-ring vote counts with 0.35 proximity; can affect but weakly. |
| S7 Outside radius | 60km vote, far radius 20km | PASS | Row stored for diagnostics but `counted=false`, reporters exclude it, status remains `unknown`. |
| S8 Freshness | 2h-old opposing vote | PASS | Age factor decays weight; old vote counted less (0.833 confidence toward fresh side). |
| S9 Ageing out | 3 votes older than 3h | PASS | Not counted, reporters `0`, rows kept, status `unknown`. |
| S10 Rate limit | Same device 10 min later, then 30 min later | PASS | 20-minute symmetric observation-time limit rejects 10 min; accepts 30 min. |
| S11 One device one voice | Same device votes closed then open | PASS | Latest observation wins; reporters count devices, not rows. |
| S12 Hours coalesce | Open vote with hours, later bare open votes | PASS | Newest non-null per hour column kept; bare votes do not erase hours. |
| S13 Archive day | 23:50+01 and 00:05+01 evidence | PASS | Archive day is evidence day in market timezone (`Africa/Algiers`), not cron/UTC day. |
| S14 Sticky open | Open then closed same day | PASS | `open` sticky in history; closing hour preserved. |
| S15 Admin override | Active override, then expired override | PASS | Active admin override beats traders, source `admin`, confidence `1.000`; expired ignored. |
| S16 Reputation movement | Agreeing votes, quiet recompute, dissent | PASS | +4 on state-transition agreement; no farming on quiet recompute. (Dissent path exercised by harness setup; detailed dissent score not separately asserted beyond existing identity tests.) |
| S17 Prune semantics | 31d and 29d rows | PASS | Rows older than 30 days by `observed_at` deleted; 29d kept. |
| S18 Shop queue | Add shop claim, approve, re-review | PASS | Claim pending -> approved publishes exactly one shop `sim-lab-claim-<id>`; re-review refused with `22023`. |
| S19 Ownership claim | Claim existing shop with phone/whatsapp | PASS | Updates in place, no duplicate shop, `verified_owner=true`; existing non-null phone preserved, missing whatsapp filled (coalesce semantics). |
| S20 Cross-market claim | Claim shop from another market slug | PASS | Refused (`22023`). |
| S21 Review gate | Authenticated non-reviewer calls `review_shop_claim` | PASS | Refused with `42501`. |
| S22 Forecasts | 3 users/day1, edit by user3, day2 separate | PASS | One row per (market, day, user); edit replaces, does not add voter; other day untouched. |
| S23 Market isolation | Votes in sim-lab | PASS | `sntp-el-hamiz` remains unchanged. |
| S24 History persistence | Two different days snapshotted | PASS | Each day keeps its own history row. |

## Findings / caveats

1. **Test harness issue fixed, not production bug:** cleanup deleted forecast rows while audit trigger inserted history row with FK to forecast; test-only cleanup now disables `forecast_audit` during reset.
2. **Expectation correction, not production bug:** `counted` boolean renders as `false` in psql text, not `f`.
3. **Semantic clarification (product/code as-is):** ownership claim uses `coalesce(existing_shop_field, claim_field)`. It fills missing fields but does not overwrite existing phone/whatsapp/image/coords. This is safe against accidental overwrite but means owner cannot correct an existing wrong phone through this claim path.
4. **Confidence meaning:** confidence is weighted consensus ratio, not probability of ground truth. UI should be read as “consensus strength”.
5. **No weekly single vote:** weekly forecast is independent day rows, not one vote covering whole week.

## Recommendation

- Treat SQL consensus/history/shop/forecast logic as **simulation-verified** for covered scenarios.
- Do **not** claim end-to-end verified until: signed Play build on device passes vote/forecast/shop flows with real Integrity, and internal purchase flow passes `verify-purchase` + RTDN + entitlement.
- Consider a product decision on S19: whether owner-verified claim should be allowed to update existing phone/whatsapp after review. Currently it cannot.
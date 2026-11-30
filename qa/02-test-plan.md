# SNTP Market — test plan (Phase 1)

Build: CI artifact `sntp-debug-apk` from run `46357707487`, commit `9dadc98`.
Device: `IR7X5DJ7KZGEHMS8` (RMX3910), Android — checked free before starting (launcher, no foreign app).
Backend: new Supabase project `achhfcaxesujgglcjqdk`; Edge functions not yet deployed, so server-dependent cases are BLOCKED until deployment and recorded as such.

## Entry criteria
- [x] 4 CI workflows green on `9dadc98` (Android `46357707487`, Edge `46357707468`, SQL `46357707416`, pages `46357706673`).
- [x] Device free (no foreign inspector app resumed).
- [ ] Edge functions deployed — pending; server cases marked BLOCKED, not PASS.

## Priority and cases
Every `C-*`, `R-*`, `SC-*` in `qa/00-coverage-ledger.md` maps to one of these groups.

| Group | Priority | Cases | Conditions |
|---|---|---|---|
| G1 onboarding + store link | P0 | C-01-01…04, C-09-06…08, R-08, R-12, R-13, SC-01, SC-02 | cold start, restart, AR/FR, night mode, 200% text |
| G2 layout + a11y | P1 | R-05, R-06, R-07, SC-07, SC-08 | font scale, rotation, RTL, dark + dark store card |
| G3 consent/permissions/notification | P0 | C-09-02, SC-04, R-11 | permission dialog must NOT appear over intro |
| G4 markets + cache | P0 | C-15-01, R-01, R-03, SC-11 | 2 markets, airplane mode, «غير مؤكد» |
| G5 votes + forecasts | P0 | C-03-01/02, C-04-01, C-11-01…04, R-02 | blocked until Edge deployed |
| G6 shops + claims + ads | P1 | C-05-01…05, C-06-01…04, C-08-01…03, C-12-01…05, R-09 | moderation queue; paid badge |
| G7 purchases | P0 | C-10-01, R-04, SC-10 | blocked until Play products/RTDN exist |
| G8 deletion + account | P0 | C-14-01/02, R-10 | blocked until Edge deployed |

## Evidence per case
`qa/artifacts/run-YYYYMMDD-HHMM/case-<ID>/` with `before.png`, `after.png`, `ui.xml`, `logcat.txt` (adb `uiautomator dump` + `logcat -d`). UI tree drives taps; screenshots only corroborate.

## Exit criteria
- All P0 cases executed or explicitly BLOCKED with reason (no PASS without artifact).
- 0 open high/critical APP BUG.
- Each of the 3 final audit rounds on the final tree recorded in `plans/99-audit.md`.

## Gap vs ideal matrix
Only one physical device; no emulator, no second locale device, no iOS. Recorded as residual risk.

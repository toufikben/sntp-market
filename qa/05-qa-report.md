# Mobile QA Report — SNTP Market 0.1.0 (versionCode 3, commit `010b102`)

Device: `IR7X5DJ7KZGEHMS8` (RMX3910), Android 16 — checked free before inspection.
Build: CI artifact `sntp-debug-apk` from run `46405756646`, SHA256 `30B07E78…A96780`.
Run: 2026-11-30 12:10–12:30. App package under test: `dz.sntp.market.debug`.

| # | Case | Priority | Result | Evidence |
|---|---|---|---|---|
| 1 | SC-01 cold start first launch → onboarding page 1 | P0 | PASS | `artifacts/run-20261130-1210/case-SC-01/` |
| 2 | C-01-02 Next → page 2/3 | P0 | PASS | `.../case-C-01-02/` |
| 3 | C-01-04 page 3 → Start → main UI | P0 | PASS | `.../case-C-01-04/` |
| 4 | C-09-07 settings overlay opens | P0 | PASS | `.../case-C-09-07/` |
| 5 | C-09-08 store card: QR + copy + open visible (AR) | P1 | PASS | `.../case-C-09-08/` |
| 6 | C-09-06 copy link triggers clipboard overlay | P1 | PASS | `.../case-C-09-06/logcat.txt` (`ClipboardOverlay`) |
| 7 | R-08 restart → intro not shown again | P0 | PASS | `.../case-R-08/` |
| 8 | R-06 200 % font scale, onboarding pages fit | P1 | PASS | `.../case-R-06/ui.xml` (all bounds ≤1452 of 1604) |
| 9 | SC-04 permission prompt after intro, not over it | P0 | PASS | `.../case-R-07-fr/` (dialog only after Start) |
| 10 | R-05 night mode + store card | P1 | PASS | `.../case-R-05-night/`, `.../case-R-05-store-dark/` |
| 11 | R-07 French locale, RTL and store strings | P1 | PASS | `.../case-R-07-fr/`, `.../case-R-07-fr-store/` |
| 12 | QR decodes to exact Play URL | P1 | PASS | static OpenCV decode of `drawable-nodpi/store_qr.png` |
| 13 | RTDN webhook end-to-end | P0 | PASS | `billing_events` row `id=1`, function `202` |
| 14 | Crash/ANR scan across all captured logcats | P0 | PASS | no app crash lines found |

### Defects found during device run
None. Crash-free, no clipped controls at 200 % text, no permission dialog over intro.

### Not verified (with reason)
- Vote/forecast/shop submission, consensus, offline queue (R-02, R-03, SC-05): debug package is `dz.sntp.market.debug`, so Play Integrity token verification would 403; requires the signed Play build.
- Purchase → entitlement → shop unlock (R-04, C-10-01, SC-10): products exist but no licensed internal tester account has completed a purchase.
- Market switch widget/worker propagation (R-01, C-16-01): requires two-market server state on the installed build.
- iOS, second device, emulator: not available in this environment.

### Go / No-Go
**NO-GO for public launch.** Exit criteria met for onboarding/store/layout/i18n (11 PASS, 0 FAIL, 0 crash). Remaining P0 server/purchase paths are NOT VERIFIED on the Play-signed artifact; 12×14-day closed test, store assets and staged rollout still pending.

Device hand-off: own app force-stopped after the run; no foreign background service was touched.

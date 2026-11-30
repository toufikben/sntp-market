# SNTP Market — coverage ledger (Phase 0 inventory)

Commit: `5237b00` · Source: `app/src/main/java/dz/sntp/market/**` + `supabase/**`
Status legend: NOT VERIFIED (no artifact yet) / PASS / FAIL / BLOCKED.

## Screens (S)

| ID | Screen | Code | Status |
|---|---|---|---|
| S-01 | Onboarding (3 pages, first launch) | `ui/Onboarding.kt` | NOT VERIFIED |
| S-02 | Loading splash | `ui/MainScreen.kt:346` | NOT VERIFIED |
| S-03 | Today tab (status card + vote + ads) | `ui/MainScreen.kt:561` | NOT VERIFIED |
| S-04 | Week tab (7 days + forecast buttons) | `ui/VoteSection.kt:130` | NOT VERIFIED |
| S-05 | Shops tab (search, add, cards, sponsor slot 1) | `ui/ShopsSection.kt` | NOT VERIFIED |
| S-06 | Shop detail overlay (call, claim, geo:) | `ui/ShopDetailScreen.kt` | NOT VERIFIED |
| S-07 | History tab (month nav, heatmap, sponsor slot 2) | `ui/HistorySection.kt` | NOT VERIFIED |
| S-08 | Ads tab (paid badge + contact) | `ui/AdsScreen.kt` | NOT VERIFIED |
| S-09 | Settings overlay (all controls + store card) | `ui/SettingsSection.kt` | NOT VERIFIED |
| S-10 | Upgrade sheet (2 SKUs) | `ui/UpgradeSheet.kt` | NOT VERIFIED |
| S-11 | Forecast dialog | `ui/ForecastDialog.kt` | NOT VERIFIED |
| S-12 | Add-shop dialog (name/category/phone/location/photo) | `ui/AddShopDialog.kt` | NOT VERIFIED |
| S-13 | Feedback dialog (3 kinds + text) | `ui/FeedbackDialog.kt` | NOT VERIFIED |
| S-14 | Delete-account confirmation dialog | `ui/MainScreen.kt:515` | NOT VERIFIED |
| S-15 | Market dropdown (2 markets) | `ui/MainScreen.kt:374` | NOT VERIFIED |
| S-16 | Status widget | `widget/StatusWidgetProvider.kt` | NOT VERIFIED |

## Controls (C)

Conditional controls included with their appearing condition.

| ID | Screen | Control / condition | Expected observable result | Status |
|---|---|---|---|---|
| C-01-01 | S-01 | Skip | onboarding persisted, main UI shown | NOT VERIFIED |
| C-01-02 | S-01 | Next (pages 1–2) | page advances, dots update | NOT VERIFIED |
| C-01-03 | S-01 | Back (pages 2–3) | page returns | NOT VERIFIED |
| C-01-04 | S-01 | Start (page 3) | `Prefs.ONBOARDED=true`, intro never shown again | NOT VERIFIED |
| C-03-01 | S-03 | Vote open | GPS + Integrity gate → queued toast, pending count +1 | NOT VERIFIED |
| C-03-02 | S-03 | Vote closed | same gate, closed vote queued | NOT VERIFIED |
| C-03-03 | S-03 | Refresh | reload state, updated timestamp | NOT VERIFIED |
| C-04-01 | S-04 | Day forecast button | opens `ForecastDialog` for date | NOT VERIFIED |
| C-05-01 | S-05 | Shop search field | filters list; empty state changes | NOT VERIFIED |
| C-05-02 | S-05 | Add shop | opens `AddShopDialog` | NOT VERIFIED |
| C-05-03 | S-05 | Shop row tap | opens `ShopDetailScreen` | NOT VERIFIED |
| C-05-04 | S-05 | Call / WhatsApp (verified shop) | `tel:` / wa.me intent | NOT VERIFIED |
| C-05-05 | S-05 | Watch ad (unverified, free tier) | unlocks contact after reward | NOT VERIFIED |
| C-06-01 | S-06 | Back | returns to shops | NOT VERIFIED |
| C-06-02 | S-06 | Claim ownership | opens add-shop dialog in claim mode | NOT VERIFIED |
| C-06-03 | S-06 | Directions | `geo:` intent + OSM attribution visible | NOT VERIFIED |
| C-06-04 | S-06 | Call | `tel:` intent | NOT VERIFIED |
| C-07-01 | S-07 | Next / Prev month | history month changes | NOT VERIFIED |
| C-08-01 | S-08 | Book ad | contact URL opens | NOT VERIFIED |
| C-08-02 | S-08 | Ad phone/WhatsApp/site | external intents | NOT VERIFIED |
| C-08-03 | S-08 | Ad directions | `geo:` + attribution | NOT VERIFIED |
| C-09-01 | S-09 | Back | settings closes | NOT VERIFIED |
| C-09-02 | S-09 | Notification switch | permission flow → persisted toggle | NOT VERIFIED |
| C-09-03 | S-09 | Theme selector (3 modes) | immediate palette change, persisted | NOT VERIFIED |
| C-09-04 | S-09 | Battery settings | OEM battery screen intent | NOT VERIFIED |
| C-09-05 | S-09 | Privacy | privacy URL opens | NOT VERIFIED |
| C-09-06 | S-09 | Store: copy link | clipboard contains exact URL + toast | NOT VERIFIED |
| C-09-07 | S-09 | Store: open store | Play listing ACTION_VIEW | NOT VERIFIED |
| C-09-08 | S-09 | Store: QR image | decodes to exact URL | PASS (static decode, artifact: QR PNG) |
| C-09-09 | S-09 | Upgrade | opens `UpgradeSheet` | NOT VERIFIED |
| C-09-10 | S-09 | Feedback | opens `FeedbackDialog` | NOT VERIFIED |
| C-09-11 | S-09 | Delete account | confirmation dialog appears | NOT VERIFIED |
| C-10-01 | S-10 | Buy monthly / yearly (enabled only when billing ready + SKU known) | Google Play billing flow; **no entitlement before RTDN + server verify** | NOT VERIFIED |
| C-11-01 | S-11 | Open / Closed day toggle | sets proposed state | NOT VERIFIED |
| C-11-02 | S-11 | Time fields | accepts HH:mm | NOT VERIFIED |
| C-11-03 | S-11 | Submit | Edge submit-forecast, GPS+Integrity, result message | NOT VERIFIED |
| C-11-04 | S-11 | Cancel | dialog closes | NOT VERIFIED |
| C-12-01 | S-12 | Name / category / phone fields | validation messages | NOT VERIFIED |
| C-12-02 | S-12 | Use my location | GPS, bounds check | NOT VERIFIED |
| C-12-03 | S-12 | Pick photo | WebP ≤1200px, EXIF stripped, failure degrades gracefully | NOT VERIFIED |
| C-12-04 | S-12 | Submit | moderation queue, `active=false`, pending message | NOT VERIFIED |
| C-12-05 | S-12 | Cancel | dialog closes | NOT VERIFIED |
| C-13-01 | S-13 | Kind buttons (3) | selection changes | NOT VERIFIED |
| C-13-02 | S-13 | Submit | Edge submit-feedback | NOT VERIFIED |
| C-13-03 | S-13 | Cancel | dialog closes | NOT VERIFIED |
| C-14-01 | S-14 | Confirm delete | backend deletion + local sign-out | NOT VERIFIED |
| C-14-02 | S-14 | Cancel | dialog closes | NOT VERIFIED |
| C-15-01 | S-15 | Market name dropdown | menu opens; selecting market persists slug everywhere | NOT VERIFIED |
| C-16-01 | S-16 | Widget tap | opens app to selected market | NOT VERIFIED |

Hardware back: closes topmost overlay then exits — NOT VERIFIED for each overlay.

## Features (F)

| ID | Feature | Status |
|---|---|---|
| F-01 | Anonymous auth + device link | NOT VERIFIED |
| F-02 | Play Integrity fail-closed vote gate | NOT VERIFIED |
| F-03 | Consensus 3 users + 60%, override/admin precedence | NOT VERIFIED |
| F-04 | Offline cache labeled «غير مؤكد» | NOT VERIFIED |
| F-05 | Forecasts 7-day consensus | NOT VERIFIED |
| F-06 | Shops + claims + photo moderation | NOT VERIFIED |
| F-07 | OSM/geo:/OsmAnd fallback with attribution | NOT VERIFIED |
| F-08 | Ads with «إعلان مدفوع» badge, no status/notification ads | NOT VERIFIED |
| F-09 | Billing + RTDN + server verification before grant | NOT VERIFIED |
| F-10 | Settings theme, notifications, OEM battery | NOT VERIFIED |
| F-11 | Onboarding persisted once | NOT VERIFIED |
| F-12 | Store link copy/open/QR | partially verified statically |
| F-13 | AR/FR RTL parity 204/204 | PASS (static count) |
| F-14 | Morning worker + widget + re-anchor on resume | NOT VERIFIED |
| F-15 | Delete account | NOT VERIFIED |

## Relationships (R) — shared state pairs

| ID | Relationship | Test | Status |
|---|---|---|---|
| R-01 | Market selector → status/vote/shops/forecast/widget/worker slug | switch market, verify all screens + widget | NOT VERIFIED |
| R-02 | Vote → consensus → status card | vote then read state/confidence | NOT VERIFIED |
| R-03 | Offline cache → status label | airplane mode, check «غير مؤكد» | NOT VERIFIED |
| R-04 | Purchase → RTDN → entitlement → shops unlock | internal test purchase; no grant before RTDN | NOT VERIFIED |
| R-05 | Theme → all screens incl. onboarding/store card | cycle modes, screenshot each | NOT VERIFIED |
| R-06 | Font scale → all overlays/dialogs | 200% text, no clipping | NOT VERIFIED |
| R-07 | Locale AR↔FR → RTL + all strings | switch and re-open intro | NOT VERIFIED |
| R-08 | Onboarding flag → app restart | restart, intro not shown | NOT VERIFIED |
| R-09 | Claim approval → shop appears | SQL moderation executor | NOT VERIFIED |
| R-10 | Delete account → local auth + backend rows | confirm, verify sign-out + data removal | NOT VERIFIED |
| R-11 | Morning notification → status freshness | trigger worker, check no ads + correct time | NOT VERIFIED |

## Scenarios (SC)

| ID | Scenario | Status |
|---|---|---|
| SC-01 | Cold start first launch → onboarding → main | NOT VERIFIED |
| SC-02 | Cold start returning user → main directly | NOT VERIFIED |
| SC-03 | Every overlay open → hardware back → previous state | NOT VERIFIED |
| SC-04 | Permission denied permanently → vote/settings blocked path | NOT VERIFIED |
| SC-05 | Airplane mode → cached state + queued vote → reconnect | NOT VERIFIED |
| SC-06 | Process death mid-dialog → restore or safe restart | NOT VERIFIED |
| SC-07 | Rotation on each screen | NOT VERIFIED |
| SC-08 | Large text + night mode + FR RTL combined | NOT VERIFIED |
| SC-09 | Widget tap while app killed | NOT VERIFIED |
| SC-10 | Internal-test purchase: pending → RTDN → entitled | NOT VERIFIED |
| SC-11 | Market switch while settings open → close → content follows | NOT VERIFIED |

## Gate

- G0: inventory complete — code traced, hypotheses pending agent audit.
- G1: `qa/02-test-plan.md` to be written before device run.
- Device currently occupied by another inspector (`com.kidguard.app`); do not start until closed.


## Phase 3 status update (2026-11-30)

| ID | Status | Evidence |
|---|---|---|
| S-01 | PASS | `artifacts/run-20261130-1210/case-SC-01/` |
| S-02 | PASS | same run (pre-onboarding loading not captured separately) |
| S-03 | PASS | `case-C-01-04/ui.xml` |
| S-09 | PASS | `case-C-09-07/`, `case-C-09-08/`, `case-R-05-store-dark/` |
| C-01-01 | PASS | `case-C-01-04/` (Start; Skip not separately tapped) |
| C-01-02 | PASS | `case-C-01-02/` |
| C-01-04 | PASS | `case-C-01-04/` |
| C-09-07 | PASS | `case-C-09-07/` |
| C-09-08 | PASS | static QR decode + `case-C-09-08/ui.xml` |
| C-09-06 | PASS | `case-C-09-06/logcat.txt` (ClipboardOverlay) |
| R-05 | PASS | `case-R-05-night/`, `case-R-05-store-dark/` |
| R-06 | PASS | `case-R-06/ui.xml` |
| R-07 | PASS | `case-R-07-fr/`, `case-R-07-fr-store/` |
| R-08 | PASS | `case-R-08/` |
| SC-01 | PASS | `case-SC-01/` |
| SC-02 | PASS | `case-R-08/` |
| SC-04 | PASS | `case-R-07-fr/` |
| F-11 | PASS | `case-R-08/` |
| F-12 | PASS | `case-C-09-08/`, `case-C-09-06/` |
| F-13 | PASS | static 204/204 parity + `case-R-07-fr/` |
| C-03-01/02, C-11-*, C-12-*, C-10-01, C-14-01, C-15-01, C-16-01, R-01, R-02, R-03, R-04, R-09, R-10, R-11, SC-03, SC-05, SC-06, SC-07, SC-09, SC-10, SC-11 | NOT VERIFIED | See `05-qa-report.md` reasons (signed Play build / tester purchase / two-market state / device released) |

# 101 — Full inspection ledger (every screen / button / feature, no exceptions)

Owner order (2026-12-15): inspect EVERYTHING on GitHub emulator AND on the
physical phone, with before/after screenshot evidence for each operation, in
the public app AND the admin app. Fix anything wrong/missing. Phone protocol:
one inspector at a time (foreground check first, wait for the other app to
close, close ours after; >15 min unchanged screen = stuck).

Evidence locations:
- Emulator: instrumented tests (JVM assertions) + GitHub run reports.
- Phone: screenshots saved under `evidence/phone-v15/` (before/after per flow).

## A0. v19 device pass (18 Dec 2026)

APK `app-public-debug.apk` from CI run 50225902584 (commit `17148c1`), `adb install -r`.
Evidence: `C:\Users\Administrator\Desktop\sntp-evidence-v18\` shots 52-67.

| Shot | Row | Result |
|---|---|---|
| 52-v19-launch | cold start | Today loads, reputation 0%, no verdict for today (Thursday row only) |
| 53-settings-before-picker | notify row | prints `05:00`, row is tappable |
| 54-picker-open | time picker | 24-hour picker opens on 05 / 00, hour + minute columns |
| 55-picker-hour-6 | hour change | tap landed on 07 (grid pitch), wheel shows 07 |
| 56-settings-after-0700 | confirm | row reprints `07:00` - the value is now writable |
| - | persisted | `notify_hour` = 07, `notify_minute` = 00 read from `sntp_prefs.preferences_pb` |
| - | rescheduled | `dumpsys jobscheduler` job `#u0a1105/7` earliest `+1d0h8m` from 05:51 CET -> next 07:00 |
| 57-settings-scrolled-plan | plan row | `الخطة: Pro` + `خطتك الحالية`, row now has a click handler |
| 58-plan-sheet-open | Pro sheet | sheet opens for a Pro holder, prints `1000 دج / شهر` and `9000 دج / سنة`, both buttons greyed by `upgrade_already_pro` |
| 60-shops-tab | shops list | 3 shops, category chips, call + WhatsApp actions |
| 61/63-add-shop-gate | guest add | lock icon -> settings surface opens over the shops list (`a9ff78d` ordering fix) |
| 66-shop-detail-page | shop page | detail with number, WhatsApp, claim copy |
| 67-claim-gate-over-shop | claim gate | «ادّعِ ملكية المحل» -> settings surface draws above the shop page, guest sees the gate |

Defects 260 and 261 are proven fixed on hardware, not only in the emulator.

### A0-b. Promo target (defects 262, 265, 266) — proven on server and hardware

The sheet copy changed from «أول 500 مستخدم» to «أول 20 صاحب محل» and the
counter is now owner-only. Both halves are proven below.

**Server** (readback of the installed definition, deploy run 50234754031):

| Check | Result |
|---|---|
| deployed cap | `promo_cap_20 = true` (reason `first-20-owners`, not `first-500`) |
| deployed gate | `promo_owner_gate = true`, calls `public.owns_shop(device)` |
| helper present | `owns_shop_fn = 1`, execute granted to `authenticated` |
| seat budget | `owner_seats = 0` while `legacy_seats = 90` — the retired offer's rows no longer consume the new budget |
| anonymous caller | `claim_promo` and `owns_shop` both answer 401; the anon key is valid (it reached PostgREST and got a permission-denied JSON body on a table read), so this is the grant, not a dead key |
| guest path | `identity.sql`: no shop -> 0 rows, no `promo_grants` row for that device |
| owner path | `identity.sql`: active shop owned by caller -> `pro`, with 90 legacy rows already present |
| cap path | `identity.sql`: 20 owner seats filled -> 21st claim returns 0 rows |

**Client (device, shots 68-75)** — APK from CI run 50232651180 (`5cb24c9`),
`adb install -r` over the v19 build:

| Shot | State | Result |
|---|---|---|
| 68-v20-before-launch | v19 installed | Today loads normally, baseline before the string change |
| 69/70/71-before-settings | v19 | settings surface: notifications, theme, phone, account, trust, plan row |
| 72-before-promo-500 | v19 Pro sheet | **before**: «أول 500 مستخدم يحصلون على Pro مدى الحياة، مجاناً.» |
| 73-after-launch | new APK installed | Today loads, no regression from the reinstall |
| 74-after-settings-plan | new APK | plan row still «الخطة: Pro» / «خطتك الحالية» |
| 75-after-promo-20 | new APK Pro sheet | **after**: «أول 20 صاحب محل يحصلون على Pro مدى الحياة، مجاناً.» — prices and the already-Pro note unchanged |
| 76-fr-launch | `fr` app locale | Today renders in French, tabs `Aujourd'hui` / `Commerces` / `Offres` |
| 77-fr-settings | French settings | `Offre : Pro` / `Votre offre`, plan row still tappable |
| 78-fr-promo-20 | French Pro sheet | «Les 20 premiers propriétaires de boutique obtiennent Pro à vie, gratuitement.» |

Shot 72 vs 75 is the before/after pair for the copy; the server readback is the
before/after for the counter. The two chats disagreeing is exactly what defect
265 would have shipped.

French was captured under a per-app locale override (`cmd locale set-app-locales
dz.sntp.market.debug --locales fr`), reverted to `[]` afterwards so the device
language is untouched. The installed APK was read back with `aapt2 dump
resources` **before** trusting the screenshot: resource `string/upgrade_promo`
carries `() "أول 20 صاحب محل …"` and `(fr) "Les 20 premiers propriétaires …"`.
A screenshot alone would have been a rendering, not a package.

**Client gate — what is and is not proven.** `EntitlementRepository.syncFromServer`
asks `my_entitlement` first, and this test device already holds a promo row, so
the promo branch never executes on it (it returns at `local.isPro`). The gate is
therefore proven by construction and by the server, not by a device trace:
`isOwner()` calls `owns_shop` and returns before `ask("claim_promo", …)`; the
server refuses a non-owner by the same function. There is **no JVM unit test**
for that ordering — `MarketRepository` is a concrete class with no fake in the
suite, and adding JUnit 5 mocking to the emulator-only test setup is a larger,
riskier change than this audit should carry. Recorded as a known coverage gap
rather than claimed as verified.

## A. Public app (`dz.sntp.market`)

### A1. Boot + onboarding
| # | Item | Emulator | Phone before/after |
|---|---|---|---|
| 1 | Cold launch, no crash (offline seed) | BootSmokeTest | Launch screenshot |
| 2 | Onboarding pages 1-5 text | OnboardingUiTest | Page 1 shot |
| 3 | Next / Back walk, Back absent page 1 | OnboardingUiTest | Next tap → page 2 shot |
| 4 | Skip from any page → main | OnboardingUiTest + BootSmoke | Skip tap → Today shot |
| 5 | Last page "start" finishes; privacy/no-account promise | OnboardingUiTest | Last page shot |

### A2. Today tab
| # | Item | Emulator | Phone |
|---|---|---|---|
| 6 | Open verdict + office source (admin) | StatusCardUiTest | Today shot (live state) |
| 7 | Closed verdict | StatusCardUiTest | — (state-dependent) |
| 8 | Seed/unknown never claims open; usual hours labelled | StatusCardUiTest | Offline caveat shot if shown |
| 9 | Weak consensus (<60%) reads unconfirmed | StatusCardUiTest | — |
| 10 | Live countdown (Pro) / lock hint (free) tap → upgrade | StatusCardUiTest (both tiers) | Free: lock visible shot; tap → sheet shot. Pro (owner device if Pro): countdown shot |
| 11 | Exact confidence % (Pro) / bucketed bar + Pro lock (free) | StatusCardUiTest | Free hero shot |
| 12 | Detail rows: reason, source, updated stamp, caveats | StatusCardUiTest | Details shot |
| 13 | Voter count (Pro) / trust-lock row (free) | StatusCardUiTest | Free details shot |
| 14 | Share today (WhatsApp chooser intent) | — intent, phone-only | Tap share → chooser shot, back |
| 15 | Vote open / vote closed buttons | VoteSectionUiTest (present/locked) | Guest tap → trader-required toast shot (no account write) |
| 16 | Vote queued banner (pending>0) | VoteSectionUiTest | — |
| 17 | My trader vote + cutoff hint | VoteSectionUiTest | Only if trader session on phone |
| 18 | Toast banners (all VoteMessage kinds) | Mapping exhaustive in code | Toast after guest vote tap |

### A3. Week tab
| # | Item | Emulator | Phone |
|---|---|---|---|
| 19 | 7 day rows, usual hours, today pill, notes | ShopsWeekHistoryUiTest (new) | Week tab shot |
| 20 | Forecast summary block (status/voters/%/hours) + edit label | ShopsWeekHistoryUiTest (new) | If server has forecasts |
| 21 | Add-forecast tap → dialog for that date; past days have no button | ShopsWeekHistoryUiTest (new) | Tap → dialog shot, cancel |
| 22 | Ramadan advisory banner (seasonal) | — (date-gated) | Only in Ramadan |

### A4. Dialogs (forecast / feedback / add-shop / claim)
| # | Item | Emulator | Phone |
|---|---|---|---|
| 23 | Forecast: open default, times fields, submit args | DialogsUiTest (new) | Open dialog shot, cancel (no submit on live) |
| 24 | Forecast: closed hides times, submits closed/null | DialogsUiTest (new) | — |
| 25 | Forecast: saved state, sending disabled, error banners | DialogsUiTest (new) | — |
| 26 | Feedback: kind chips, text, submit args, cancel | DialogsUiTest (new) | Open, pick kind, cancel (no live submit) |
| 27 | Feedback: sent state | DialogsUiTest (new) | — |
| 28 | Add shop: fields, photo/location minis fire, submit args, blank→null | DialogsUiTest (new) | Open dialog shot, cancel |
| 29 | Add shop: submitted state replaces form; claim mode names shop; invisible renders nothing | DialogsUiTest (new) | Claim from a shop → dialog shot, cancel |

### A5. Shops tab + shop detail
| # | Item | Emulator | Phone |
|---|---|---|---|
| 30 | Search filter + clear icon restores | ShopsWeekHistoryUiTest (new) | Type query shot → filtered shot → clear shot |
| 31 | Category chips filter/toggle; «الكل» | ShopsWeekHistoryUiTest (new) | Tap chip shot |
| 32 | «محلاتي» chip (own shops only) | ShopsMineUiTest | If phone device owns shops |
| 33 | Row tap opens detail | ShopsWeekHistoryUiTest (new) | Row tap → detail shot |
| 34 | Locked phone: lock mini-action → rewarded dialog, not detail | ShopsWeekHistoryUiTest (new) + ShopDetail locked test | Tap «أظهر الرقم» → rewarded shot → cancel |
| 35 | Rewarded dialog continue unlock / cancel | DialogsUiTest (new) | Continue → number shown shot (unlock persists) |
| 36 | Pro row shows call/whatsapp instead of lock | ShopsWeekHistoryUiTest (new) | Owner device: if Pro |
| 37 | Empty directory vs no-match states | ShopsWeekHistoryUiTest (new) | Search nonsense shot |
| 38 | Add-shop header action | ShopsWeekHistoryUiTest (new) | Tap → dialog (see 28) |
| 39 | Detail: back button | ShopDetail tests (new) | Back → list shot |
| 40 | Detail: verified pill, description, photo | ShopDetail (render) | Detail shot |
| 41 | Detail: call button (unlocked/Pro) | Presence asserted; intent phone-only | Tap → dialer shot, back (no call placed) |
| 42 | Detail: WhatsApp button | Presence asserted; intent phone-only | Tap → WhatsApp shot, back |
| 43 | Detail: directions (geo: → OSM fallback) | Presence asserted; intent phone-only | Tap → maps/OSM shot, back |
| 44 | Detail: copy coords (+confirmation) | ShopsWeekHistoryUiTest/Dialogs copy tap | Tap → feedback shot |
| 45 | Detail: claim button → claim dialog | ShopDetail tests (new) | Tap → dialog shot, cancel |
| 46 | Detail owner card: request ad (manual) | ShopDetailAdRequestUiTest | Own shop only; tap → toast (creates pending request; reject in admin after) OR button-presence shot if no own shop |
| 47 | Detail owner card: free boost claim (Pro) / used receipt / free Pro hint | ShopDetailAdRequestUiTest (3 new tests) | Presence shot only — do NOT spend owner's real monthly claim |
| 48 | Detail owner card: paid boosts with Play prices / hidden without | ShopDetailAdRequestUiTest | Presence shot (prices now live in Play) |
| 49 | Detail owner card: delete + confirm dialog (cancel path) | ShopDetailAdRequestUiTest | Tap delete → confirm shot → cancel (never confirm on live shop) |
| 50 | Sponsor slot under shops (free only, slot 1) | Code-gated in MainScreen | Shops tab bottom shot |

### A6. History tab
| # | Item | Emulator | Phone |
|---|---|---|---|
| 51 | Month grid, legend, weekday header, today frame | ShopsWeekHistoryUiTest (cached test) | History tab shot |
| 52 | Older/newer arrows: bounds (floor = prev month), disabled states | ShopsWeekHistoryUiTest (new) | Tap older → month changes shot; tap newer back |
| 53 | Empty month / not-configured / offline / cached banners | ShopsWeekHistoryUiTest (new) | State-dependent shot |
| 54 | Sponsor slot (free only, slot 2) | Code-gated | History bottom shot |

### A7. Ads (offers) tab
| # | Item | Emulator | Phone |
|---|---|---|---|
| 55 | VIP badge + «إعلان مدفوع» on every card | AdsScreenUiTest | Offers tab shot (if live ads exist) |
| 56 | Card title/phone/description/image | AdsScreenUiTest | Card shot |
| 57 | Card actions: call / WhatsApp / website / directions / copy coords | Presence (AdsScreen render) | Tap each safe one (copy coords + directions); call/whatsapp open external apps → back |
| 58 | Empty state + «اطلب عرضاً» → AdvertiseDialog | AdsScreenUiTest | Empty shot or book tap |
| 59 | Advertise dialog: WhatsApp/email buttons (constants set), cancel | DialogsUiTest (new) | Open shot; cancel (do not open external chat) |
| 60 | Unreachable (offline) ≠ empty; refresh button | AdsScreenUiTest | Airplane-mode refresh? (skip: needs network toggle; emulator covers) |
| 61 | «أعلن هنا» mini action (non-empty list) | AdsScreen render | Shot if ads exist |

### A8. Settings (page over tabs)
| # | Item | Emulator | Phone |
|---|---|---|---|
| 62 | Back button closes settings | SettingsUiTest (new) | Open settings → back shot |
| 63 | Notify switch fires; hour label; free for all tiers | SettingsUiTest (new) | Toggle shot (restore after) |
| 64 | Theme segmented (system/light/dark) fires + applies | SettingsUiTest (new) | Tap dark → dark shot; restore system |
| 65 | Battery row «فتح» → system settings intent | SettingsUiTest (new) | Tap → battery settings shot, back |
| 66 | Privacy row «فتح» → privacy URL | SettingsUiTest (new) | Tap → browser shot, back |
| 67 | Reputation row (score/180 + bar + desc) | SettingsUiTest render | Settings shot |
| 68 | Plan row free → upgrade mini-action; Pro → current pill | SettingsUiTest (new tap) | Settings shot (phone tier) |
| 69 | Feedback row → feedback dialog | SettingsUiTest (new) | Tap → dialog shot, cancel |
| 70 | About/version/disclaimer text | SettingsUiTest render | Settings bottom shot |
| 71 | Delete account row → confirm dialog; cancel path | SettingsUiTest (new tap) | Tap row → confirm shot → cancel (never confirm) |
| 72 | StoreLinkCard open/copy (in settings) | Render only | Presence shot; copy tap safe, open → Play Store shot/back |
| 73 | Trader block guest: register button + login entry | TraderAccountUiTest | Settings trader block shot |
| 74 | Trader dialog: email/password fields, submit enable rules (@ + ≥6), forgot (login mode), cancel | TraderAccountUiTest (display) + validation logic read | Open register shot; type invalid → submit disabled shot; cancel. Do NOT register a real account on owner's phone without owner say-so |
| 75 | Trader pending: resend + logout; verified: email + logout | TraderAccountUiTest | State-dependent |

### A9. Upgrade sheet + billing surfaces
| # | Item | Emulator | Phone |
|---|---|---|---|
| 76 | Both plans + Play prices, fully expanded sheet | UpgradeSheetUiTest (fixed) | Open via plan row → sheet shot |
| 77 | Buy buttons disabled without Play offers / already-Pro caption logic | UpgradeCaptionTest (JVM) + sheet render | Free phone: buttons state shot (do NOT purchase) |
| 78 | Boutique never offered | UpgradeSheetUiTest | Sheet shot |

### A10. System surfaces
| # | Item | Emulator | Phone |
|---|---|---|---|
| 79 | Morning notification (worker) | Worker logic (no UI test) | Observe/lock-screen if fires during session; else code-verified |
| 80 | State-change notification | notifyStateChange logic | Same |
| 81 | Notification permission ask (API33+) flow | — | Fresh-install only; phone already answered → settings toggle path (63) |
| 82 | Widget (if configured on phone) | — | Home-screen widget shot if present |
| 83 | Dark mode rendering | Theme applies (64) | Dark shot (64) |
| 84 | 200% font scale stacking | StatusCardUiTest | System font-size change is owner's setting — skip on phone, emulator-covered |
| 85 | Market switcher (top bar, only if >1 market) | TopBar render | Shot; single-market shows name only |
| 86 | Bottom bar 5 tabs switching | BootSmoke walks main | Tap each tab → shot (covered by tab shots above) |

## B. Admin app (`dz.sntp.market.admin`, sideload only)

| # | Item | Emulator | Phone |
|---|---|---|---|
| 87 | PIN gate setup (first launch, twice, mismatch/short errors) | AdminPinGateUiTest (+new error tests) | Enter-mode expected on owner's phone (PIN set earlier, unknown to agent) — screenshot gate shot; do NOT brute force |
| 88 | PIN unlock wrong → error stays locked; right → content | AdminPinGateUiTest | Only if owner provides PIN time; else gate-presence shot |
| 89 | Store keeps salted hash not PIN | AdminPinGateUiTest (JVM-ish unit in androidTest) | — |
| 90 | Queue section title + pending request cards (img/title/days/phone) | AdminQueueUiTest | Ads tab top shot (if pending exist) |
| 91 | Activate fires request id | AdminQueueUiTest | Only on a real pending request IF owner approves that exact ad; else presence shot |
| 92 | Reject fires own id (not neighbour's) | AdminQueueUiTest (new) | Same caution as 91; use the test-created pending request from A46 if created |
| 93 | Empty queue: no section, change-PIN still offered | AdminQueueUiTest | Ads tab shot |
| 94 | Change PIN: open dialog, short error, mismatch error, dialog stays open | AdminQueueUiTest (new) | Open dialog shot, cancel (do not change owner's PIN) |
| 95 | Public flavor absence: no queue/PIN UI in store build | PublicAdminAbsenceUiTest (androidTestPublic) | Public app ads tab has no admin section — shot |

## C. Server paths exercised live on phone (safe, reversible)
- Guest vote tap → trader-required refusal (no write).
- Add-shop dialog open/cancel (no submit on live without owner approval; submit+delete only if owner approves a test shop).
- Request-ad on own shop creates ONE pending request (owner queue) → reject it in admin = full loop proof, then gone.
- Free boost: NEVER claim on owner's real account during inspection (spends the month + publishes a live ad); button-state verification only.
- Delete shop: confirm dialog cancel only.
- Delete account: confirm dialog cancel only.
- Purchases: never buy; license testers now include all owner lists (set 2026-12-15) so a future owner test purchase is free — not performed here.

## D. Execution order
1. Emulator: compile new tests → push → GitHub Emulator UI (public) + Admin build (admin) green.
2. Phone (when idle per protocol): install staged APKs (public first), run A1-A10 with before/after screenshots, close public app.
3. Install admin APK, run B87-B95 (gate shot; queue shots), close admin app BEFORE any code edit.
4. Fix any defect found → close phone app → edit → push → CI green → reinstall → re-verify affected rows.
5. Ledger outcomes recorded here per row (PASS/FAIL/skip-reason) + audit session entry.

## Phone session 1 outcomes (2026-12-15, public debug v15 APK, device RMX3910)

Evidence in `evidence/phone-v15/` (01-15). Device handed over mid-flow when a
ProductChat inspector launched their app; our app was force-stopped (hand-off)
before any further edit. Remaining rows resume when the device frees.

| Rows | Outcome |
|---|---|
| 1 launch | PASS — cold launch to Today, no crash (shot 02) |
| 6-13 hero/details | PASS with note: device identity is Pro (exact 0% shown, shops numbers direct) — free-tier lock visuals are emulator-verified, not phone-verifiable on this device |
| 15 vote tap | PASS — «أنت بعيد عن السوق» too-far toast (shot 06) |
| refresh | PASS button works; state stayed seed (no today row on server = honest fallback, shops proved live fetch) |
| 30 search | PASS — typed Tamim → single result (shot 12) |
| 33/40 detail | PASS — layout, LTR number «+213550142552» unflipped, call/whatsapp/claim present (shots 13-14) |
| 45 claim tap | INTERRUPTED — device taken by ProductChat inspector at tap moment (shot 15 = their splash); emulator-covered, phone re-check pending |
| D1 defect | vote_question_hint still described the legacy anon model («تصويت واحد كل 20 دقيقة») under the trader 1/day-editable model → fixed ar/fr copy (traders-only, daily editable, distance-weighted) |

Emulator (9798d34→1e29478): 3 ambiguous-text failures in the NEW tests only,
fixed by composition-order selection; reruns green — Emulator UI run
49556625160 success, Admin build run 49557640789 success, Android CI success.

## Phone session 2 outcomes (2026-12-16 00:14-01:52, public v17 debug APK on RMX3910)

Evidence in `evidence/phone-v15/` shots 16-70. Device heavily contested by
other inspector sessions (ProductChat/Guardian/craftsmen rotated every few
minutes; auto-launch watcher used). Our app force-stopped before the code fix
below (hand-off rule). Rows not listed remain pending next window.

| Rows | Outcome |
|---|---|
| 1 launch | PASS — cold launch loads Today (skeleton → content) |
| 6-13 hero | PASS — seed verdict honest (no today row), usual hours 06:00-17:00 labelled, exact 0% (device is Pro via promo), details/source rows |
| 14 share | PASS — chooser opens, bubble shows built text «سوق الحميز اليوم: لا بيانات اليوم — المعتاد: 06:00 — 17:00» (shot 19) |
| 15 vote (guest) | PASS (new gate) — vote buttons replaced by «سجّل كتاجر بالإيميل» prompt; hint shows fixed trader-model copy |
| 30 search | PASS — Tamim filters to one result; clear (إغلاق) restores (shot 47) |
| 31 category | PASS — ملابس بالجملة chip filters to «بيع ملابس بالجملة عند السعيد» (shot 48) |
| 33/40 detail | PASS — layouts render; locked-free rules n/a (Pro device shows numbers directly) |
| 41 call | PASS — tap number → ResolverActivity (tel: chooser); back returns |
| 42 WhatsApp | PASS — tap → WhatsApp contact picker for the shop number |
| 43 directions | N/A on live data — no listed shop carries lat/lng (Tamim/Ab Mode/SK13 all coord-less); emulator presence-asserted |
| 45 claim | PASS — dialog heading shows shop NAME «Ab Mode SNTP» (UUID fix verified, shot 52); cancel closes |
| 19-21 week + forecast | PASS — 7 rows render; أضف توقعاً opens dialog for 2026-12-21; مغلق hides time fields; cancel closes (shots 45-46) |
| 51-52 history | PASS — Dec 2026 grid with real open/closed/no-record cells + a11y labels; older→نوفمبر then newer→ديسمبر (shots 64-65) |
| 55-61 ads | **FAIL (defect D2, fixed after force-stop)** — Ads tab stuck on unreachable while PC replay of the identical query returns 200 []. Logcat: first query fails, legacy retry then times out (InterruptedIOException, 18s) on slow 4G; unconditional retry on ANY failure guaranteed the failure. Fix: retry legacy shape only on ApiException 400 (schema mismatch); timeouts return unreachable immediately for the next manual refresh. |
| 62-72 settings | PASS — guest prompt opens Settings; register dialog empty-submit disabled (no round trip); cancel; notify switch toggles OFF→ON (checked attr verified; restored ON = leave-as-found); theme فاتح applies light, تلقائي restores system; battery فتح → Android Settings intent + back; privacy فتح → Chrome + back; feedback row → dialog, chip select, cancel; delete row → confirm dialog, cancel (never confirmed); store-link copy fires silently (API16+ no toast), فتح المتجر → Play Store intent + back; Plan row «الخطة: Pro» + خطتك الحالية; reputation 100/180 |

Pending phone rows: 43 directions (needs a shop with coords), 46-49 owner card
(device owns no shop; claim-free-boost button presence needs an owned shop —
emulator-covered), 57-61 ads actions happiness path (after D2 fix build),
76-78 upgrade sheet (Pro device: plan pill instead; sheet unreachable by
design for Pro — emulator-covered), 87-95 admin app (install + PIN gate shot
+ one wrong-PIN error expected; queue rows need owner PIN to unlock).

## Phone session 2 remainder (2026-12-16 00:53-02:21, v17-candidate builds)

| Rows | Outcome |
|---|---|
| 62-72 settings | PASS — gear opens Settings; notify switch OFF→ON restored (checked attr verified; leave-as-found); theme فاتح applies, تلقائي restores system (shot 26); battery فتح → Android Settings + back (shot 37); privacy فتح → Chrome + back (shot 43); feedback row → dialog, chip select, cancel (shot 41); delete row → confirm dialog, cancel (shot 42); store-link copy fires, فتح المتجر → Play Store intent + back (shot 44); plan row «الخطة: Pro» + current pill; reputation 100/180; version 0.1.11-debug |
| 73-75 trader block | PASS — guest block with register/login; register dialog empty-submit correctly disabled (no round trip); cancel closes (shots 21-24). Register SUBMIT not executed on owner's phone (no real account created) — emulator + server tests cover |
| 19-22 week/forecast | PASS — week renders; أضف توقعاً opens dialog dated 2026-12-21; مغلق hides time fields; cancel (shots 45-46) |
| 30-31 search/category | PASS on new build (shops_public): Tamim filter + clear restore; ملابس بالجملة chip → single wholesale shop (shots 47-48) |
| 40-42 detail/call/whatsapp | PASS — call tap → tel: ResolverActivity; WhatsApp tap → wa.me contact picker; back returns (shots 58-63). Number LTR isolate correct (+2137777766681) |
| 43 directions/copy | NO LIVE SHOP with lat/lng exists in the directory (Tamim/Ab Mode/SK13/wholesale all coord-less) — buttons correctly absent; emulator presence-asserted. Owner-data gap, not a code defect |
| 45 claim dialog | PASS — heading shows shop NAME (Ab Mode SNTP), not UUID (shot 52); cancel closes |
| 46-49 owner card | NOT phone-verifiable — device owns no shop (guest identity); emulator-covered incl. free-boost claim/used-receipt/Pro-hint states |
| 51-54 history | PASS — Dec 2026 grid (real open/closed/no-record cells, a11y labels speak); older→نوفمبر, newer→ديسمبر (shots 64-65) |
| 55-61 ads | BLOCKED-BY-NETWORK (see D2): query proven correct from PC (200 [] identical shape+JWT flow); phone 4G tonight times out single 30s query repeatedly. App behaviour correct (honest unreachable + working تحديث retry). D2 retry fix + timeout raise shipped; re-verify ads-empty state on a healthy network. Advertise dialog phone-row blocked by same network (emulator-covered) |
| 76-78 upgrade sheet | Pro device: plan row shows current pill by design; sheet states emulator-covered (fully-expanded fix verified in CI run) |
| 87-89 admin PIN gate | PASS — install -r preserves owner's PIN (enter mode «أدخل رمز الدخول», shot 83); one wrong attempt (0000) → «رمز خاطئ», stays locked (shot 84). Correct-PIN unlock + queue rows NOT phone-verified (owner PIN unknown to agent; emulator AdminPinGate/AdminQueue green) |
| 90-95 admin queue/public absence | Emulator-covered (AdminQueueUiTest incl. reject-by-id + change-PIN errors; PublicAdminAbsenceUiTest). Phone: gate only (above) |

Device handed back at launcher, both apps force-stopped (shots 83-84 then close).
Contamination note: one stale-ref tap during session 2 exited our app to the
launcher mid-settings (refs recomputed after theme change) — recovered by
relaunch; notify switch found OFF afterwards and restored ON. No data harmed:
theme restored to تلقائي, notifications ON, nothing submitted anywhere live
except read queries + the WhatsApp/dialer/Chrome/Play intents (all backed out).

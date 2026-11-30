# Static findings (Phase 2) — commit `010b102`

Every Phase 0 hypothesis was resolved statically or queued for device testing.

| ID | Finding | Disposition |
|---|---|---|
| SF-01 | Billing v3 purchase state inverted; expiry ignored | Fixed in `_shared/billing.ts`; Edge CI `46364163537` |
| SF-02 | Verified purchase never wrote `entitlements` | Fixed via `_shared/entitlements.ts`; direct RTDN invoke produced `billing_events` row `id=1` |
| SF-03 | RTDN secret fallback `__unset__`, no revoke | Fixed; fail-closed + constant-time; webhook responded `202` with correct secret |
| SF-04 | Stored access token reused past `exp` | Fixed in `AuthManager`; unit test added; Android CI `46364163535` |
| SF-05 | Payment sheet closed on failed grant | Fixed; `buyError` stays visible, no `activeSku` on failure |
| SF-06 | Acknowledgement before server verification | Fixed; callback-driven ack after verification |
| SF-07 | `claim_promo`/`my_entitlement` anon device forgery | Fixed; auth-derived device, JWT sent by client; SQL CI `46364163454` |
| SF-08 | `link_device` reputation inheritance | Fixed; no cross-identity transfer; SQL test updated |
| SF-09 | Notification prompt over onboarding | Fixed; effect waits for `booted && onboarded` |
| SF-10 | Boot flash / network-gated onboarding | Fixed with `booted` tri-state |
| SF-11 | Onboarding insets/font-scale/TalkBack | Fixed (insets, scroll, semantics, stable button width) |
| SF-12 | Store-link silent failure / double toast | Fixed (copy fallback, single toast, reset) |
| SF-13 | `submit-shop` NaN coords, no server proximity | Fixed (type check + Haversine) |
| SF-14 | Forecast horizon in UTC not `Africa/Algiers` | Fixed (Intl time zone) |
| SF-15 | Purchase token stripped of `.`/`~`; cross-device token hijack | Fixed (allowlist + 409 conflict) |
| SF-16 | **service_role lacked table grants** — Edge writes failed silently | Fixed in `0002` grant block, applied live; RTDN evidence row confirmed |
| SF-17 | Play Billing Library 7.1.1 rejected by Play | Upgraded to 8.0.0; new callback shape; Android CI `46364163535` |

### Device-only hypotheses (queued for Phase 3)
- RTL mirroring of onboarding/store card at 200 % font and night mode (R-05/R-06/R-07).
- Permission denial path and notification fade (SC-04, R-11).
- Market switch propagation to widget/worker (R-01).
- Offline cache label and queued vote replay (R-03, SC-05).
- Purchase → entitlement → shops unlock (R-04) blocked until a licensed internal tester buys.
- Widget tap after process death (SC-09).

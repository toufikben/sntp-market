#!/usr/bin/env python3
r"""SNTP Market — Google Play publishing (Publishing API v3, no fastlane).

Dependencies:
    pip install google-auth requests

Credentials: a service-account JSON key, read from `--key`, or from
`SERVICE_ACCOUNT_JSON` (raw body, as kept in the GitHub secret), or
`GOOGLE_APPLICATION_CREDENTIALS`. OAuth scope is the only one there is:
`https://www.googleapis.com/auth/androidpublisher`.

Reads the listing from `store/listing/<locale>/`:

    store/listing/ar/title.txt
    store/listing/ar/short_description.txt
    store/listing/ar/full_description.txt
    store/listing/ar/whats_new.txt
    store/listing/images/icon-512.png                  -> icon
    store/listing/images/feature-graphic-1024x500.png -> featureGraphic
    store/listing/screens/*.png                       -> phoneScreenshots

Examples:
    # did the service account get invited, and does the app exist?
    ./play_publish.py whoami --package dz.sntp.market

    # fill the listing only (idempotent: images are deleted then re-uploaded)
    ./play_publish.py listing --package dz.sntp.market --locale-map ar=ar-SA,fr=fr,en=en-US

    # build the AAB in CI, then upload it as a draft release on internal testing
    ./play_publish.py upload --package dz.sntp.market \
        --aab app/build/outputs/bundle/release/app-release.aab \
        --mapping app/build/outputs/mapping/release/mapping.txt \
        --track internal --status draft --retain-existing \
        --release-notes-file ar-DZ=store/listing/ar/whats_new.txt \
        --release-notes-file fr-FR=store/listing/fr/whats_new.txt
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from typing import Any, Dict, List

try:
    import requests
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account
except ImportError:  # pragma: no cover
    sys.exit("Missing dependencies. Run: pip install google-auth requests")

SCOPE = "https://www.googleapis.com/auth/androidpublisher"
HOST = "https://androidpublisher.googleapis.com"
BASE = f"{HOST}/androidpublisher/v3/applications"
UPLOAD = f"{HOST}/upload/androidpublisher/v3/applications"

PACKAGE = "dz.sntp.market"
VALID_STATUSES = ("draft", "inProgress", "halted", "completed")
LOCALES = ("ar", "fr", "en")
IMAGE_CAP = 15 * 1024 * 1024  # edits.images.upload maxSize, verified
# Yearly ceiling = monthly ceiling x this. 9, not 12: the DZ anchor itself is
# 9000 vs 1000x12, i.e. three months free, and the ceiling must keep that ratio
# instead of selling a year at the monthly cap.
YEARLY_MONTHS = 9


class ShadowedRetention(Exception):
    """Play accepts the edit but warns that older retained codes are shadowed."""


# ----------------------------------------------------------------------- helpers


def log(msg: str) -> None:
    print(msg, flush=True)


def make_session(key_path: str | None) -> AuthorizedSession:
    raw = os.environ.get("SERVICE_ACCOUNT_JSON")
    if key_path:
        creds = service_account.Credentials.from_service_account_file(key_path, scopes=[SCOPE])
    elif raw:
        creds = service_account.Credentials.from_service_account_info(json.loads(raw), scopes=[SCOPE])
    elif os.environ.get("GOOGLE_APPLICATION_CREDENTIALS"):
        creds = service_account.Credentials.from_service_account_file(
            os.environ["GOOGLE_APPLICATION_CREDENTIALS"], scopes=[SCOPE]
        )
    else:
        sys.exit("No credentials: pass --key or set SERVICE_ACCOUNT_JSON")
    return AuthorizedSession(creds)


def check(resp: requests.Response, what: str) -> Dict[str, Any]:
    if not resp.ok:
        sys.stderr.write(f"\n{what} failed: HTTP {resp.status_code}\n{resp.text}\n")
        raise SystemExit(1)
    body = resp.json() if resp.content else {}
    return body if isinstance(body, dict) else {}


def read(path: str) -> str:
    with open(path, encoding="utf-8") as fh:
        return fh.read().strip()


def _sha256(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def locale_list(arg: str | None) -> List[str]:
    """`ar=ar,fr=fr-FR` -> ['ar', 'fr-FR']"""
    return [v for v in locale_map(arg).values()] or list(LOCALES)


def locale_map(arg: str | None) -> Dict[str, str]:
    """`ar=ar-DZ,fr=fr` -> {'ar': 'ar-DZ', 'fr': 'fr'}"""
    out: Dict[str, str] = {}
    for pair in (arg or "").split(","):
        pair = pair.strip()
        if pair:
            src, _, dst = pair.partition("=")
            out[src.strip()] = dst.strip()
    return out


# ------------------------------------------------------------------ edit plumbing


def insert_edit(s: AuthorizedSession, pkg: str) -> str:
    r = s.post(f"{BASE}/{pkg}/edits", headers={"Content-Length": "0"})
    edit = check(r, "edits.insert")
    log(f"edit inserted: {edit['id']}")
    return str(edit["id"])


def delete_edit(s: AuthorizedSession, pkg: str, edit_id: str) -> None:
    r = s.delete(f"{BASE}/{pkg}/edits/{edit_id}")
    if not r.ok:
        log(f"warning: edit {edit_id} not discarded (HTTP {r.status_code})")


def validate_edit(s: AuthorizedSession, pkg: str, edit_id: str) -> None:
    r = s.post(f"{BASE}/{pkg}/edits/{edit_id}:validate", headers={"Content-Length": "0"})
    if r.ok:
        log("edit validated")
        return
    text = r.text or ""
    # Play reports this as a 403 on validate when an older versionCode is kept
    # on the track next to a newer one. It is a retention warning, not a reason
    # to refuse the release: every device gets the newer code anyway.
    if "cannot be downloaded by any devices" in text:
        log("warning: an older version code on this track is shadowed by the new "
            "one — dropping it from the release instead of keeping it")
        raise ShadowedRetention(text)
    sys.stderr.write(f"\nedits.validate failed: HTTP {r.status_code}\n{text}\n")
    raise SystemExit(1)


def commit_edit(
    s: AuthorizedSession, pkg: str, edit_id: str, changes_not_sent_for_review: bool
) -> None:
    """Commit the edit.

    `changesNotSentForReview` is only accepted when Play has pending Console
    changes; sending it otherwise is rejected just as firmly as omitting it when
    it is required. So try the preferred form, and fall back to the other one —
    an edit cannot be committed twice, but a rejected commit leaves it intact.

    The fallback is announced on its own line. It used to be a parenthetical
    glued onto the success message, which read as a detail of a successful
    commit rather than as "the flag you asked for was NOT honoured" — that is
    exactly how the v19 internal upload went to review unnoticed (defect 268).
    """
    attempts = [True, False] if changes_not_sent_for_review else [False]
    last = ""
    for flag in attempts:
        params = {"changesNotSentForReview": "true"} if flag else {}
        r = s.post(f"{BASE}/{pkg}/edits/{edit_id}:commit", params=params,
                   headers={"Content-Length": "0"})
        if r.ok:
            if changes_not_sent_for_review and not flag:
                log(
                    "note: changesNotSentForReview NOT honoured — Play rejected it "
                    "and this edit was committed WITHOUT it, so Play may submit "
                    "it for review"
                )
            log(f"edit {edit_id} committed")
            return
        last = f"HTTP {r.status_code}\n{r.text}"
        log(f"commit attempt (changesNotSentForReview={flag}) failed: HTTP {r.status_code}")
    sys.stderr.write(f"\nedits.commit failed:\n{last}\n")
    raise SystemExit(1)


# ------------------------------------------------------------------ edit contents


def upload_bundle(s: AuthorizedSession, pkg: str, edit_id: str, aab: str) -> int:
    size = os.path.getsize(aab)
    log(f"uploading {aab} ({size / 1e6:.1f} MB) ...")
    with open(aab, "rb") as fh:
        r = s.post(
            f"{UPLOAD}/{pkg}/edits/{edit_id}/bundles",
            params={"uploadType": "media"},
            headers={"Content-Type": "application/octet-stream"},
            data=fh,
        )
    bundle = check(r, "edits.bundles.upload")
    log(f"uploaded versionCode {bundle['versionCode']}")
    return int(bundle["versionCode"])


def upload_deobfuscation(
    s: AuthorizedSession, pkg: str, edit_id: str, code: int, path: str, kind: str
) -> None:
    log(f"uploading {kind} file {path} for versionCode {code} ...")
    with open(path, "rb") as fh:
        r = s.post(
            f"{UPLOAD}/{pkg}/edits/{edit_id}/apks/{code}/deobfuscationFiles/{kind}",
            params={"uploadType": "media"},
            headers={"Content-Type": "application/octet-stream"},
            data=fh,
        )
    check(r, f"edits.deobfuscationfiles.upload ({kind})")


def existing_version_codes(s: AuthorizedSession, pkg: str, edit_id: str, track: str) -> List[int]:
    r = s.get(f"{BASE}/{pkg}/edits/{edit_id}/tracks/{track}")
    if r.status_code == 404:
        return []
    data = check(r, f"edits.tracks.get ({track})")
    return [int(c) for rel in data.get("releases", []) for c in rel.get("versionCodes", [])]


def update_track(
    s: AuthorizedSession, pkg: str, edit_id: str, track: str, release: Dict[str, Any]
) -> None:
    r = s.put(
        f"{BASE}/{pkg}/edits/{edit_id}/tracks/{track}",
        json={"track": track, "releases": [release]},
    )
    check(r, f"edits.tracks.update ({track})")
    log(f"track {track} set to {release['status']}")


def read_listing(listing_dir: str) -> Dict[str, str]:
    """Read one locale, enforcing Play's limits before anything is uploaded.

    Play does not reject a long title or short description at upload time — the
    PUT succeeds and the failure only surfaces at validate as a 403
    ("The short description (promotional text) for the app is too long"), after
    every image has been transferred. Failing here costs nothing.
    """
    title = read(os.path.join(listing_dir, "title.txt"))
    short = read(os.path.join(listing_dir, "short_description.txt"))
    full = read(os.path.join(listing_dir, "full_description.txt"))
    for label, value, cap in (
        ("title", title, 30),
        ("short description", short, 80),
        ("full description", full, 4000),
    ):
        if len(value) > cap:
            sys.exit(
                f"{listing_dir}/{label}: {len(value)} characters, Play allows {cap}.\n"
                f"  {value!r}"
            )
    return {"title": title, "shortDescription": short, "fullDescription": full}


def update_listing(
    s: AuthorizedSession, pkg: str, edit_id: str, language: str, listing: Dict[str, str]
) -> bool:
    payload = {"language": language, **listing}
    r = s.put(f"{BASE}/{pkg}/edits/{edit_id}/listings/{language}", json=payload)
    if r.status_code == 400 and "not currently supported" in r.text:
        # Play only accepts the locale tags it knows for this app (fr is not one
        # of them; fr-FR is). Skipping one language must not discard the other.
        log(f"warning: Play does not accept language '{language}' — skipped")
        return False
    check(r, f"edits.listings.update ({language})")
    log(f"listing {language} updated (title={payload['title'][:40]!r}...)")
    return True


def clear_images(
    s: AuthorizedSession, pkg: str, edit_id: str, language: str, image_type: str
) -> None:
    """Empty one image type. Must run ONCE per type, before the uploads.

    Calling it per file is catastrophic and silent: each upload appends, each
    deleteall wipes what the previous file added, and the listing ends up with
    one screenshot out of five while every call returns HTTP 200.
    """
    r = s.delete(f"{BASE}/{pkg}/edits/{edit_id}/listings/{language}/{image_type}")
    if not r.ok and r.status_code != 404:
        check(r, f"edits.images.deleteall ({language}/{image_type})")


def replace_image(
    s: AuthorizedSession, pkg: str, edit_id: str, language: str, image_type: str, path: str
) -> None:
    if os.path.getsize(path) > IMAGE_CAP:
        sys.exit(f"{path} exceeds the 15 MiB edits.images.upload cap")
    with open(path, "rb") as fh:
        r = s.post(
            f"{UPLOAD}/{pkg}/edits/{edit_id}/listings/{language}/{image_type}",
            params={"uploadType": "media"},
            headers={"Content-Type": "image/png"},
            data=fh,
        )
    body = check(r, f"edits.images.upload ({language}/{image_type})")
    stored = body.get("image") or {}
    log(f"image {language}/{image_type} <- {os.path.basename(path)} "
        f"(HTTP {r.status_code}, id={str(stored.get('id', ''))[:10]}, "
        f"sha1={str(stored.get('sha1', ''))[:8]})")


def update_details(
    s: AuthorizedSession, pkg: str, edit_id: str, details: Dict[str, str]
) -> None:
    r = s.put(f"{BASE}/{pkg}/edits/{edit_id}/details", json=details)
    check(r, "edits.details.update")
    log(f"details updated: {details}")


# ------------------------------------------------------------------ release builder


def build_release(args, version_codes: List[int]) -> Dict[str, Any]:
    release: Dict[str, Any] = {
        "status": args.status,
        # int64 fields are strings on the wire, and must list every code to
        # RETAIN — omitting older codes de-lists them.
        "versionCodes": [str(c) for c in version_codes],
    }
    if args.release_name:
        release["name"] = args.release_name
    if getattr(args, "user_fraction", None) is not None:
        release["userFraction"] = args.user_fraction
    if getattr(args, "in_app_update_priority", None) is not None:
        release["inAppUpdatePriority"] = args.in_app_update_priority
    notes = []
    for pair in getattr(args, "release_notes", None) or []:
        lang, _, text = pair.partition("=")
        if not text:
            sys.exit(f"--release-notes expects LOCALE=TEXT, got: {pair}")
        notes.append({"language": lang, "text": text})
    for pair in getattr(args, "release_notes_file", None) or []:
        lang, _, fp = pair.partition("=")
        notes.append({"language": lang, "text": read(fp)})
    if notes:
        release["releaseNotes"] = notes
    return release


def validate_release_args(args) -> None:
    if args.status not in VALID_STATUSES:
        sys.exit(f"--status must be one of {', '.join(VALID_STATUSES)}")
    frac = getattr(args, "user_fraction", None)
    if frac is not None:
        if not 0 < frac < 1:
            sys.exit("--user-fraction must satisfy 0 < fraction < 1 (0.1 means 10%)")
        if args.status not in ("inProgress", "halted"):
            sys.exit("--user-fraction only applies to inProgress or halted")


# --------------------------------------------------------------------- subcommands


def cmd_whoami(args) -> None:
    s = make_session(args.key)
    edit_id = insert_edit(s, args.package)
    try:
        tracks = check(s.get(f"{BASE}/{args.package}/edits/{edit_id}/tracks"), "edits.tracks.list")
        for t in tracks.get("tracks", []):
            rels = t.get("releases", [])
            codes = [c for r in rels for c in r.get("versionCodes", [])]
            log(f"track {t.get('track')}: {len(rels)} release(s), codes={codes}")
    finally:
        delete_edit(s, args.package, edit_id)
    log(f"OK — authenticated and authorised for {args.package}")


def cmd_subs_apply(args) -> None:
    """Sell the plans everywhere, priced from the Algerian anchor.

    A base plan can be ACTIVE and still be sold in one country. Play then shows
    no price anywhere else and refuses a promo code there, which a reviewer sees
    as broken billing. The Console page that would fix this errors out for this
    app, so the change goes through the API.

    The anchor is the price already live in Algeria, read from the resource
    itself rather than hard-coded: if the owner changes 1000 DZD in the Console,
    the next run widens from the new number instead of resurrecting the old one.
    `pricing:convertRegionPrices` does the currency work with Play's own
    country-specific pricing patterns, so no exchange rate is guessed here.

    Only `basePlans` is in the update mask. Subscription offers (the 30-day free
    trial the promo code relies on) are separate resources and are not touched.

    A raw conversion is not a price. 1000 DZD converts to about $7.22, which is
    above the point where a stranger buys an app they have never heard of and
    above every local competitor in the markets this app could plausibly reach.
    So each generated price is clamped to a per-currency ceiling before it is
    sent, and the clamp is logged: a price is a business decision, and silently
    passing through whatever the exchange rate said is how a good product gets
    filed under "too expensive" in a store nobody revisits.

    The ceiling is per currency *and* per plan length. A yearly plan capped at the
    monthly ceiling would sell twelve months for the price of one, so the yearly
    ceiling is the monthly ceiling times [YEARLY_MONTHS] — the same "three months
    free" ratio the Algerian anchor already carries (9000 / 12 vs 1000).
    """
    s = make_session(args.key)
    products = [p.strip() for p in args.products.split(",") if p.strip()]

    def parse_ceilings(spec: str) -> Dict[str, Dict[str, Any]]:
        out: Dict[str, Dict[str, Any]] = {}
        for pair in spec.split(","):
            if "=" not in pair:
                continue
            cur, amount = pair.split("=", 1)
            whole, _, frac = amount.strip().partition(".")
            out[cur.strip().upper()] = {
                "currencyCode": cur.strip().upper(),
                "units": whole or "0",
                "nanos": int((frac or "0").ljust(2, "0")[:2]) * 10_000_000,
            }
        return out

    monthly_ceilings = parse_ceilings(args.max_price)
    yearly_ceilings = parse_ceilings(args.max_price_yearly) if args.max_price_yearly else {
        cur: {
            "currencyCode": cur,
            "units": str(int(cap["units"]) * YEARLY_MONTHS + int(cap["nanos"] / 1e9 * YEARLY_MONTHS)),
            "nanos": 0,
        }
        for cur, cap in monthly_ceilings.items()
    }

    def clamped(
        region_price: Dict[str, Any], label: str, yearly: bool
    ) -> Dict[str, Any]:
        """The generated price, or the ceiling if it is dearer. Anchor never moves."""
        cap = (yearly_ceilings if yearly else monthly_ceilings).get(
            (region_price.get("currencyCode") or "").upper()
        )
        if not cap:
            return region_price
        value = int(region_price.get("units", "0")) + int(region_price.get("nanos", 0)) / 1e9
        limit = int(cap["units"]) + cap["nanos"] / 1e9
        if value > limit:
            log(
                f"    {label}: {region_price.get('currencyCode')} {value:.2f} "
                f"-> {cap['units']}.{cap['nanos'] // 10_000_000:02d} (ceiling)"
            )
            return dict(cap)
        return region_price

    r = s.get(f"{BASE}/{args.package}/subscriptions", params={"pageSize": 100})
    data = check(r, "monetization.subscriptions.list")
    by_id = {sub.get("productId"): sub for sub in data.get("subscriptions", [])}
    missing = [p for p in products if p not in by_id]
    if missing:
        sys.exit(f"not found in Play: {missing} (present: {sorted(by_id)})")

    for product_id in [p for p in by_id if p not in products]:
        log(f"skipped {product_id}: not in --products, left exactly as it is")

    for product_id in products:
        sub = by_id[product_id]
        log(f"subscription {product_id}")
        version = None
        for bp in sub.get("basePlans", []):
            # ISO-8601 duration ("P1Y", "P1M", "P30D"): no "YEAR" substring exists,
            # and missing it priced the yearly plan at the monthly ceiling.
            _dur = (bp.get("autoRenewingBasePlanType") or {}).get(
                "billingPeriodDuration", ""
            ).upper()
            _y = re.search(r"(\d+)Y", _dur)
            _m = re.search(r"(\d+)M", _dur)
            yearly = bool((_y and int(_y.group(1)) >= 1) or (_m and int(_m.group(1)) >= 12))
            anchor = next(
                (rc for rc in bp.get("regionalConfigs", []) if rc.get("regionCode") == args.anchor),
                None,
            )
            if not anchor or not anchor.get("price"):
                sys.exit(f"{product_id}/{bp.get('basePlanId')}: no {args.anchor} price to anchor on")
            price = dict(anchor["price"])
            conv = check(
                s.post(
                    f"{BASE}/{args.package}/pricing:convertRegionPrices",
                    json={"price": price},
                ),
                "monetization.convertRegionPrices",
            )
            converted = conv.get("convertedRegionPrices", {})
            other = conv.get("convertedOtherRegionsPrice") or {}
            version = (conv.get("regionVersion") or {}).get("version")
            if not converted or not version:
                sys.exit(f"{product_id}: price conversion returned nothing usable")

            configs = []
            for region, entry in sorted(converted.items()):
                region_price = entry.get("price") or {}
                configs.append(
                    {
                        "regionCode": region,
                        # The anchor keeps its exact number: a round trip through
                        # the converter must not turn 1000 DZD into 1000.01.
                        "price": price if region == args.anchor else clamped(region_price, region, yearly),
                        "newSubscriberAvailability": True,
                    }
                )
            if not any(c["regionCode"] == args.anchor for c in configs):
                configs.append(
                    {"regionCode": args.anchor, "price": price, "newSubscriberAvailability": True}
                )

            bp["regionalConfigs"] = configs
            bp["otherRegionsConfig"] = {
                "usdPrice": clamped(
                    other.get("usdPrice") or {"currencyCode": "USD", "units": "5"},
                    "USD-new",
                    yearly,
                ),
                "eurPrice": clamped(
                    other.get("eurPrice") or {"currencyCode": "EUR", "units": "5"},
                    "EUR-new",
                    yearly,
                ),
                "newSubscriberAvailability": True,
            }
            # Output-only: sending them back is rejected or ignored depending on
            # the field, and neither is worth the risk on a live product.
            bp.pop("state", None)
            log(
                f"  base plan {bp.get('basePlanId')}: {len(configs)} region(s), "
                f"anchor {args.anchor} {price.get('currencyCode')} {price.get('units')} "
                f"+{int(price.get('nanos', 0)) // 10_000_000:02d}, "
                f"regionsVersion={version}, usd={other.get('usdPrice')}"
            )

        sub.pop("archived", None)
        # Play rejects the patch outright without a listing in the app's default
        # language, even when the mask only touches basePlans. Console-created
        # products can come back with empty listings, so supply the default one
        # (values match the strings the sheet shows) and keep any that exist.
        listings = sub.get("listings") or []
        # Correct a title written by an earlier run whose yearly detection failed
        # (the yearly product was listed as monthly).
        _want = "SNTP Pro — سنوي" if yearly else "SNTP Pro — شهري"
        for _l in listings:
            if _l.get("languageCode", "").lower().startswith("ar") and _l.get("title") != _want:
                _l["title"] = _want
                log(f"  corrected ar listing title to {_want}")
        sub["listings"] = listings
        if not any(l.get("languageCode", "").lower().startswith("ar") for l in listings):
            title = "SNTP Pro — شهري" if not yearly else "SNTP Pro — سنوي"
            listings.append(
                {
                    "languageCode": "ar",
                    "title": title,
                    "description": "بلا رعاية · أرقام المحلات · واتساب مباشر",
                    "benefits": ["بلا رعاية", "أرقام المحلات", "واتساب مباشر"],
                }
            )
            sub["listings"] = listings
            log(f"  added default ar listing ({title})")
        if not version:
            log(f"  {product_id}: no base plan returned, nothing to widen")
            continue
        if args.dry_run:
            log(f"  DRY RUN: not patching {product_id}")
            continue

        resp = s.patch(
            f"{BASE}/{args.package}/subscriptions/{product_id}",
            params={
                # listings must ride along: Play validates the whole resource on
                # patch and rejects it without a default-language listing, even
                # though the listing may already exist in the Console.
                "updateMask": "basePlans,listings",
                "regionsVersion.version": version,
                "latencyTolerance": "PRODUCT_UPDATE_LATENCY_TOLERANCE_LATENCY_TOLERANT",
            },
            json=sub,
        )
        check(resp, f"monetization.subscriptions.patch {product_id}")
        log(f"  patched {product_id}")

    # Read back what Play now holds, so the log is the evidence rather than a
    # promise that the patch was accepted.
    r = s.get(f"{BASE}/{args.package}/subscriptions", params={"pageSize": 100})
    data = check(r, "monetization.subscriptions.list (readback)")
    for sub in data.get("subscriptions", []):
        for bp in sub.get("basePlans", []):
            sellable = sorted(
                rc.get("regionCode") for rc in bp.get("regionalConfigs", [])
                if rc.get("newSubscriberAvailability")
            )
            log(
                f"readback {sub.get('productId')}/{bp.get('basePlanId')}: "
                f"state={bp.get('state')} sellable={len(sellable)} regions"
            )


def cmd_create_boosts(args) -> None:
    """Create the two one-time 7-day ad boost products via the API.

    The Console pricing UI is the slow path; the Developer API creates the
    same products deterministically. Prices anchor on DZD (the market this
    app serves) and every other region is converted with Play's own
    convertRegionPrices, exactly like subs-apply. PATCH with allowMissing
    is an upsert, so re-running after a price change updates in place.
    """
    s = make_session(args.key)
    products = [
        ("ad_market_7d", "إعلان السوق ٧ أيام", "Ad · market section, 7 days", "1000", False),
        ("ad_national_7d", "إعلان وطني ٧ أيام", "Ad · nationwide, 7 days", "2500", True),
    ]
    for product_id, title_ar, title_en, units, nationwide in products:
        conv = check(
            s.post(
                f"{BASE}/{args.package}/pricing:convertRegionPrices",
                json={"price": {"currencyCode": "DZD", "units": units}},
            ),
            "monetization.convertRegionPrices",
        )
        converted = conv.get("convertedRegionPrices", {})
        version = (conv.get("regionVersion") or {}).get("version")
        if not converted or not version:
            sys.exit(f"{product_id}: price conversion returned nothing usable")

        configs = []
        for region, entry in sorted(converted.items()):
            money = entry.get("price") or {}
            configs.append(
                {
                    "regionCode": region,
                    "availability": "AVAILABLE",
                    # Regional config prices are Money objects here, not the
                    # {currency, priceMicros} shape used elsewhere in the API.
                    "price": {
                        "currencyCode": money.get("currencyCode", ""),
                        "units": str(money.get("units", "0")),
                        "nanos": int(money.get("nanos", 0)),
                    },
                }
            )

        body = {
            "productId": product_id,
            "listings": [
                {
                    "languageCode": "ar",
                    "title": title_ar,
                    "description": "إعلان محلّك في تبويب العروض لمدة ٧ أيام قابلة للتجديد بالشراء مجدداً.",
                },
            ],
            "purchaseOptions": [
                {
                    "purchaseOptionId": "default",
                    "state": "ACTIVE",
                    "buyOption": {"legacyCompatible": True, "multiQuantityEnabled": False},
                    "regionalPricingAndAvailabilityConfigs": configs,
                }
            ],
        }
        log(f"{product_id}: {len(configs)} regions, DZD {units} anchor, version={version}")
        if args.dry_run:
            log("  DRY RUN: not patching")
            continue
        resp = s.patch(
            f"{BASE}/{args.package}/onetimeproducts/{product_id}",
            params={
                "regionsVersion.version": version,
                "allowMissing": "true",
                "updateMask": "listings,purchaseOptions",
                "latencyTolerance": "PRODUCT_UPDATE_LATENCY_TOLERANCE_LATENCY_TOLERANT",
            },
            json=body,
        )
        check(resp, f"monetization.onetimeproducts.patch {product_id}")
        log(f"  created/updated {product_id}")


def cmd_subs(args) -> None:
    """Which countries each subscription base plan is actually sold in.

    A base plan can be active and still be unavailable where the reviewer lives.
    Play then shows no price and refuses the promo code, which reads as "the
    subscription does not work" and is a rejection, not a bug report. The
    Console's own subscription page currently errors out, so this asks the API.
    """
    s = make_session(args.key)
    r = s.get(f"{BASE}/{args.package}/subscriptions", params={"pageSize": 100})
    data = check(r, "monetization.subscriptions.list")
    subs = data.get("subscriptions", [])
    if not subs:
        log("no subscriptions returned (created in Console only? the API now "
            "returns those too — an empty list means none exist)")
    for sub in subs:
        log(f"subscription {sub.get('productId')}")
        for bp in sub.get("basePlans", []):
            regions = sorted(
                rc.get("regionCode", "?") for rc in bp.get("regionalConfigs", [])
            )
            sellable = sorted(
                rc.get("regionCode") for rc in bp.get("regionalConfigs", [])
                if rc.get("newSubscriberAvailability")
            )
            log(f"  base plan {bp.get('basePlanId')}: state={bp.get('state')} "
                f"regions={regions} sellable={sellable}")
            # The price each region would charge. A yearly plan cheaper than the
            # monthly one is not a discount, it is a way to lose money, and it is
            # invisible in the Console because that page errors out for this app.
            for rc in bp.get("regionalConfigs", []):
                price = rc.get("price") or {}
                units = price.get("units", "0")
                nanos = int(price.get("nanos", 0))
                log(f"    {rc.get('regionCode')}: "
                    f"{price.get('currencyCode', '?')} {units}.{nanos // 10_000_000:02d}")

    # The app itself has to be available where the reviewer is, or they cannot
    # install it at all — a bigger failure than a missing price.
    edit_id = insert_edit(s, args.package)
    try:
        r = s.get(f"{BASE}/{args.package}/edits/{edit_id}/countryAvailability")
        if r.status_code == 404:
            # Not exposed for every app (a Draft app has no availability row).
            log("app availability: not returned by the API for this app (404) — "
                "check Console → Test and release → Countries/regions")
        else:
            ca = check(r, "edits.countryAvailability.get")
            countries = ca.get("country", [])
            if ca.get("restOfWorld"):
                log(f"app availability: restOfWorld=True (worldwide), "
                    f"{len(countries)} explicitly listed")
            else:
                log(f"app availability: restOfWorld=False, only {len(countries)} "
                    f"country(ies): {sorted(countries)[:40]}")
    finally:
        delete_edit(s, args.package, edit_id)


def cmd_upload(args) -> None:
    validate_release_args(args)
    s = make_session(args.key)
    edit_id = insert_edit(s, args.package)
    try:
        code = upload_bundle(s, args.package, edit_id, args.aab)
        if args.mapping:
            upload_deobfuscation(s, args.package, edit_id, code, args.mapping, "proguard")
        older = [c for c in (args.retain or []) if c < code]
        if args.retain_existing:
            older += existing_version_codes(s, args.package, edit_id, args.track)
        older = sorted({c for c in older if c < code})
        codes = [code, *older]
        try:
            update_track(s, args.package, edit_id, args.track, build_release(args, codes))
            validate_edit(s, args.package, edit_id)
        except ShadowedRetention:
            # The track keeps whatever releases still matter; a code below the
            # new one can never be served, so retaining it only blocks the edit.
            update_track(s, args.package, edit_id, args.track, build_release(args, [code]))
            validate_edit(s, args.package, edit_id)
        if args.validate_only:
            delete_edit(s, args.package, edit_id)
            log("validate-only: edit discarded, nothing published")
            return
        commit_edit(s, args.package, edit_id, args.changes_not_sent_for_review)
        log(f"\ndone: versionCode {code} on track {args.track} ({args.status})")
    except BaseException:
        delete_edit(s, args.package, edit_id)
        raise


def cmd_listing(args) -> None:
    s = make_session(args.key)
    root = args.root
    lmap = locale_map(args.locale_map)
    edit_id = insert_edit(s, args.package)
    try:
        default_language = lmap.get(args.default_language) or args.default_language
        details: Dict[str, str] = {"defaultLanguage": default_language}
        # validate (and therefore commit) refuses the whole edit with
        # "This app does not have a contact email address set", so it is not an
        # optional nicety — it is a precondition of publishing anything.
        email = args.contact_email or os.environ.get("CONTACT_EMAIL", "")
        website = args.contact_website or os.environ.get("CONTACT_WEBSITE", "")
        if email:
            details["contactEmail"] = email
        if website:
            details["contactWebsite"] = website
        update_details(s, args.package, edit_id, details)
        for dirname in LOCALES:
            language = lmap.get(dirname) or dirname
            listing_dir = os.path.join(root, dirname)
            if not os.path.isdir(listing_dir):
                sys.exit(f"missing listing directory: {listing_dir}")
            ok = update_listing(
                s,
                args.package,
                edit_id,
                language,
                read_listing(listing_dir),
            )
            if not ok:
                continue
            images = os.path.join(root, "images")
            screens = sorted(
                os.path.join(args.screens, f)
                for f in os.listdir(args.screens)
                if f.endswith(".png")
            )
            for image_type, paths in (
                ("icon", [os.path.join(images, "icon-512.png")]),
                ("featureGraphic", [os.path.join(images, "feature-graphic-1024x500.png")]),
                # Every phone screenshot in one batch, cleared once.
                ("phoneScreenshots", screens),
            ):
                paths = [p for p in paths if os.path.exists(p)]
                if not paths:
                    continue
                clear_images(s, args.package, edit_id, language, image_type)
                for path in paths:
                    replace_image(s, args.package, edit_id, language, image_type, path)
                log(f"{image_type}: {len(paths)} file(s) for {language}")
            if len(screens) < 4:
                log("warning: Play needs at least 2 phone screenshots, and 4 at "
                    "1080 px for promotional eligibility")
        validate_edit(s, args.package, edit_id)
        commit_edit(s, args.package, edit_id, args.changes_not_sent_for_review)
        log(f"\nlisting committed for the accepted languages (edit {edit_id})")
    except BaseException:
        delete_edit(s, args.package, edit_id)
        raise


def cmd_readback(args) -> None:
    """Read the committed listing back from Play — proof, not a log line."""
    s = make_session(args.key)
    edit_id = insert_edit(s, args.package)
    try:
        for language in locale_list(args.locale_map):
            r = s.get(f"{BASE}/{args.package}/edits/{edit_id}/listings/{language}")
            if r.status_code == 404:
                log(f"listing {language}: absent")
                continue
            data = check(r, f"edits.listings.get ({language})")
            log(f"listing {language}:")
            log(f"  title       ({len(data.get('title') or ''):2d}) {data.get('title')!r}")
            log(f"  short       ({len(data.get('shortDescription') or ''):2d}) {data.get('shortDescription')!r}")
            log(f"  full        ({len(data.get('fullDescription') or '')} chars)")
            for image_type in ("icon", "featureGraphic", "phoneScreenshots"):
                ir = s.get(f"{BASE}/{args.package}/edits/{edit_id}/listings/{language}/{image_type}")
                if not ir.ok:
                    log(f"  {image_type:16s} HTTP {ir.status_code} {(ir.text or '')[:160]}")
                    continue
                images = check(ir, "images.list").get("images", [])
                ids = [str(i.get("id", ""))[:10] for i in images]
                log(f"  {image_type:16s} {len(images)} image(s) {ids}")
                if args.raw and images:
                    log(f"    raw: {json.dumps(images)[:400]}")
        logs = s.get(f"{BASE}/{args.package}/edits/{edit_id}/listings")
        if logs.ok:
            langs = [l.get("language") for l in check(logs, "listings.list").get("listings", [])]
            log(f"languages present: {langs}")
        details = s.get(f"{BASE}/{args.package}/edits/{edit_id}/details")
        if details.ok:
            d = check(details, "details.get")
            log(f"details: defaultLanguage={d.get('defaultLanguage')} "
                f"contactEmail={d.get('contactEmail')} contactWebsite={d.get('contactWebsite')}")
    finally:
        delete_edit(s, args.package, edit_id)


def cmd_audit(args) -> None:
    """Read-only pre-submission sweep over the whole store record.

    Everything here is data Play already holds — no edit is committed and the
    edit is discarded, so it is safe to run against production. The point is a
    single machine-checkable pass over the things that actually block a review:
    release state per track, tester lists, image geometry, character caps, the
    contact details Play refuses to publish without, and the country
    availability of every live track.
    """
    s = make_session(args.key)
    edit_id = insert_edit(s, args.package)
    problems: List[str] = []
    try:
        log("=== tracks ===")
        tracks = check(s.get(f"{BASE}/{args.package}/edits/{edit_id}/tracks"), "edits.tracks.list")
        # A brand-new app has no live release on production, and Play refuses any
        # status but draft until one exists ("Only releases with status draft
        # may be created on draft app", HTTP 400). So a draft release is only a
        # defect once the app has shipped: before that it is the only state Play
        # accepts, and failing the audit on it reports the expected state as a
        # blocker and hides the real ones.
        #
        # The signal is production, not "any completed release anywhere": an
        # internal track holding `completed` is normal on a draft app — Play
        # still answered the alpha promote with "draft app" (defect 270).
        live_statuses = {"completed", "inProgress", "halted"}
        production_live = any(
            rel.get("status") in live_statuses
            for t in tracks.get("tracks", [])
            if t.get("track") == "production"
            for rel in t.get("releases", [])
        )
        app_is_draft = not production_live
        if app_is_draft:
            log("app has no live production release — draft releases are the "
                "only state Play accepts, so they are reported, not failed")
        for t in tracks.get("tracks", []):
            name = t.get("track")
            for rel in t.get("releases", []):
                codes = rel.get("versionCodes", [])
                log(f"track {name:12s} status={rel.get('status'):10s} "
                    f"name={(rel.get('name') or '<none>'):10s} codes={codes} "
                    f"fraction={rel.get('userFraction')}")
                if rel.get("status") in (None, "draft"):
                    if app_is_draft:
                        log(f"track {name:12s}   (draft app: expected)")
                    else:
                        problems.append(f"track {name} holds a draft release")
            if not t.get("releases"):
                log(f"track {name:12s} empty")

        log("\n=== testers ===")
        for name in ("internal", "alpha", "beta"):
            r = s.get(f"{BASE}/{args.package}/edits/{edit_id}/testers/{name}")
            if r.status_code == 404:
                log(f"{name:9s} no tester resource")
                continue
            body = check(r, f"edits.testers.get ({name})")
            groups = body.get("googleGroups") or []
            emails = body.get("emails") or []
            # email lists are not exposed by the API; only Google Groups are.
            log(f"{name:9s} groups={groups} emails_visible={len(emails)}")
            if name in ("alpha", "beta") and not groups and not emails:
                problems.append(f"{name} has no testers listed (or they are an "
                                "email list, which this API cannot see — check the Console)")

        log("\n=== country availability ===")
        for name in ("internal", "alpha", "beta", "production"):
            r = s.get(f"{BASE}/{args.package}/edits/{edit_id}/countryAvailability/{name}")
            if not r.ok:
                log(f"{name:11s} HTTP {r.status_code}")
                continue
            body = check(r, f"countryAvailability.get ({name})")
            countries = [c.get("regionCode") for c in (body.get("countries") or [])]
            sync = body.get("syncWithProduction")
            log(f"{name:11s} syncWithProduction={sync} "
                f"restOfWorld={body.get('restOfWorld')} countries={len(countries)}")
            if sync:
                log(f"{name:11s}   (availability follows production)")
            if name in ("alpha", "beta") and not sync and not countries and not body.get("restOfWorld"):
                problems.append(f"{name} is available in no country")

        log("\n=== listings ===")
        for language in locale_list(args.locale_map):
            r = s.get(f"{BASE}/{args.package}/edits/{edit_id}/listings/{language}")
            if r.status_code == 404:
                log(f"{language}: ABSENT")
                problems.append(f"listing {language} missing")
                continue
            d = check(r, f"edits.listings.get ({language})")
            title = d.get("title") or ""
            short = d.get("shortDescription") or ""
            full = d.get("fullDescription") or ""
            log(f"{language}: title={len(title)} short={len(short)} full={len(full)}")
            if not title:
                problems.append(f"{language}: empty title")
            if not full:
                problems.append(f"{language}: empty full description")
            # Image dimensions are not in the API's Image resource, so the check
            # is on the bytes: Play's sha256 must equal the local file's, which
            # proves both that the asset is the one we mean to ship and that the
            # local copy is still the uploaded one.
            for image_type, local in (
                ("icon", [os.path.join(args.root, "images", "icon-512.png")]),
                ("featureGraphic",
                 [os.path.join(args.root, "images", "feature-graphic-1024x500.png")]),
                ("phoneScreenshots", sorted(
                    os.path.join(args.screens, f) for f in os.listdir(args.screens)
                    if f.endswith(".png"))),
            ):
                ir = s.get(f"{BASE}/{args.package}/edits/{edit_id}/listings/{language}/{image_type}")
                if not ir.ok:
                    problems.append(f"{language}/{image_type}: HTTP {ir.status_code}")
                    log(f"  {image_type:16s} HTTP {ir.status_code}")
                    continue
                images = check(ir, "images.list").get("images", [])
                stored = [i.get("sha256") for i in images]
                local_sha = [_sha256(p) for p in local if os.path.exists(p)]
                log(f"  {image_type:16s} {len(images)} stored, {len(local_sha)} local")
                if not images:
                    problems.append(f"{language}/{image_type}: nothing uploaded")
                    continue
                if local_sha and sorted(stored) != sorted(local_sha):
                    problems.append(
                        f"{language}/{image_type}: stored bytes differ from the local "
                        "files (re-run the listing stage)")

        log("\n=== details ===")
        d = check(s.get(f"{BASE}/{args.package}/edits/{edit_id}/details"), "details.get")
        log(f"defaultLanguage={d.get('defaultLanguage')} "
            f"contactEmail={d.get('contactEmail')!r} contactWebsite={d.get('contactWebsite')!r}")
        if not d.get("contactEmail"):
            problems.append("no contact email — Play refuses to publish")
        langs = s.get(f"{BASE}/{args.package}/edits/{edit_id}/listings")
        if langs.ok:
            present = [l.get("language") for l in check(langs, "listings.list").get("listings", [])]
            log(f"languages present: {present}")
            default = d.get("defaultLanguage")
            if default not in present:
                problems.append(f"default language {default} has no listing")
    finally:
        delete_edit(s, args.package, edit_id)

    log("\n=== verdict ===")
    if problems:
        for p in problems:
            log(f"  BLOCKER: {p}")
        log(f"{len(problems)} problem(s)")
    else:
        log("clean: no store-level blocker found")


def cmd_promote(args) -> None:
    validate_release_args(args)
    s = make_session(args.key)
    edit_id = insert_edit(s, args.package)
    try:
        codes = sorted({args.version_code, *(args.retain or [])})
        if args.retain_existing:
            codes = sorted(set(codes + existing_version_codes(s, args.package, edit_id, args.track)))
        update_track(s, args.package, edit_id, args.track, build_release(args, codes))
        validate_edit(s, args.package, edit_id)
        if args.validate_only:
            delete_edit(s, args.package, edit_id)
            log("validate-only: edit discarded")
            return
        commit_edit(s, args.package, edit_id, args.changes_not_sent_for_review)
        log(f"\ndone: versionCode {args.version_code} on track {args.track} ({args.status})")
    except BaseException:
        delete_edit(s, args.package, edit_id)
        raise


def cmd_rollout(args) -> None:
    args.status = "completed" if args.complete else "inProgress"
    if not args.complete and args.user_fraction is None:
        sys.exit("pass --user-fraction, or --complete")
    if args.complete:
        args.user_fraction = None
    cmd_promote(args)


def cmd_halt(args) -> None:
    args.status = "halted"
    args.user_fraction = None
    cmd_promote(args)


# --------------------------------------------------------------------------- CLI


def add_common(p: argparse.ArgumentParser) -> None:
    p.add_argument("--package", default=PACKAGE, help="applicationId")
    p.add_argument("--key", help="service-account JSON key path")
    p.add_argument("--changes-not-sent-for-review", action="store_true",
                   help="commit without auto-submitting for review")


def add_release_args(p: argparse.ArgumentParser) -> None:
    p.add_argument("--track", default="internal")
    p.add_argument("--status", default="draft", choices=VALID_STATUSES)
    p.add_argument("--user-fraction", type=float)
    p.add_argument("--in-app-update-priority", type=int, choices=range(0, 6))
    p.add_argument("--release-name")
    p.add_argument("--release-notes", action="append", metavar="LOCALE=TEXT")
    p.add_argument("--release-notes-file", action="append", metavar="LOCALE=PATH")
    p.add_argument("--retain", action="append", type=int, default=[])
    p.add_argument("--retain-existing", action="store_true")
    p.add_argument("--validate-only", action="store_true")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("whoami", help="verify credentials and list the tracks")
    add_common(p)
    p.set_defaults(func=cmd_whoami)

    p = sub.add_parser("subs", help="list subscriptions and the countries each base plan sells in")
    add_common(p)
    p.set_defaults(func=cmd_subs)

    p = sub.add_parser(
        "subs-apply",
        help="sell every base plan in every country, priced from the Algerian anchor",
    )
    add_common(p)
    p.add_argument("--products", default="pro_monthly,pro_yearly",
                   help="comma-separated product ids; anything else is left untouched")
    p.add_argument("--anchor", default="DZ",
                   help="region whose live price is the anchor (default DZ)")
    p.add_argument("--max-price",
                   default="USD=4.99,EUR=4.99,GBP=4.49,CAD=6.99,AUD=7.99,CHF=4.99,"
                           "SAR=18.99,AED=18.99,QAR=18.99,KWD=1.49,BHD=1.99,OMR=1.99,"
                           "JOD=3.49,ILS=17.99,TRY=149.99,MAD=49.99,TND=14.99,LYD=22.99,"
                           "MRU=179.99,EGP=149.99",
                   help="per-currency ceiling as CUR=AMOUNT; generated prices above it "
                        "are clamped, so a conversion cannot price the app out of a market")
    p.add_argument("--max-price-yearly", default="",
                   help="yearly ceilings CUR=AMOUNT...; empty derives them as monthly x9")
    p.add_argument("--dry-run", action="store_true",
                   help="convert and print the plan, patch nothing")
    p.set_defaults(func=cmd_subs_apply)

    p = sub.add_parser(
        "create-boosts",
        help="create/update the one-time 7-day ad boost products (market + nationwide)",
    )
    add_common(p)
    p.add_argument("--dry-run", action="store_true",
                   help="convert and print the plan, patch nothing")
    p.set_defaults(func=cmd_create_boosts)

    p = sub.add_parser("upload", help="upload an AAB (and mapping) to a track")
    add_common(p)
    p.add_argument("--aab", required=True)
    p.add_argument("--mapping")
    add_release_args(p)
    p.set_defaults(func=cmd_upload)

    p = sub.add_parser("listing", help="fill the store listing + images")
    add_common(p)
    p.add_argument("--root", default="store/listing")
    p.add_argument("--screens", default="store/listing/screens")
    p.add_argument("--locale-map", default="ar=ar,fr=fr,en=en-US",
                   help="dir=language, e.g. ar=ar,fr=fr,en=en-US")
    p.add_argument("--default-language", default="ar")
    p.add_argument("--contact-email", help="support email Play requires before anything can be published")
    p.add_argument("--contact-website", help="support website")
    p.set_defaults(func=cmd_listing)

    p = sub.add_parser("readback", help="read the committed listing back from Play")
    add_common(p)
    p.add_argument("--locale-map", default="ar=ar,fr=fr-FR,en=en-US")
    p.add_argument("--raw", action="store_true", help="print the raw API response")
    p.set_defaults(func=cmd_readback)

    p = sub.add_parser("audit", help="read-only sweep of tracks, testers, listings, images, details")
    add_common(p)
    p.add_argument("--root", default="store/listing")
    p.add_argument("--screens", default="store/listing/screens")
    p.add_argument("--locale-map", default="ar=ar,fr=fr-FR,en=en-US")
    p.set_defaults(func=cmd_audit)

    p = sub.add_parser("promote", help="move an existing versionCode to a track")
    add_common(p)
    p.add_argument("--version-code", required=True, type=int)
    add_release_args(p)
    p.set_defaults(func=cmd_promote)

    p = sub.add_parser("rollout", help="widen or complete a staged rollout")
    add_common(p)
    p.add_argument("--version-code", required=True, type=int)
    p.add_argument("--complete", action="store_true")
    add_release_args(p)
    p.set_defaults(func=cmd_rollout)

    p = sub.add_parser("halt", help="halt a rollout")
    add_common(p)
    p.add_argument("--version-code", required=True, type=int)
    add_release_args(p)
    p.set_defaults(func=cmd_halt)

    args = ap.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
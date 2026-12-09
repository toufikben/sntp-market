#!/usr/bin/env bash
# يلتقط لقطات المتجر من المحاكي بالمقاس الذي يطلبه Play.
#
# المتطلبات: adb، والتطبيق مثبّت، والجهاز 1080x1920 (16:9). إطار 19.5:9 مثل
# Pixel 5 يُرفض من Play لأن نسبة 2.17 تتجاوز سقف 2:1، فلا يكفي أن يكون عريضاً.
#
# المخرجات: store-assets/01-….png. عند الفشل يُحفظ دليل تشخيصي في نفس المجلد
# (debug-frame.png + debug-ui.xml) ويُحمَّل مع الأرتِفَك لتُقرأ حالت الشاشة.
#
# لا يكبر أي لقطة ولا يقصّها: اللقطة تُلتقط بالمقاس الصحيح من الجهاز نفسه.
set -euo pipefail

PKG="dz.sntp.market.debug"
OUT="${OUT_DIR:-store-assets}"
TMPUI="${TMPDIR:-/tmp}/ui.xml"
mkdir -p "$OUT"

# MD5 of the previous accepted frame, so a tab that never opened is caught.
PREV_MD5=""

W="$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)"
PW="${W%x*}"
PH="${W#*x}"
echo "screen: $PW x $PH"
if [ "$PW" != "1080" ] || [ "$PH" != "1920" ]; then
  echo "::warning::device is ${PW}x${PH}, not 1080x1920; Play may reject the frames"
fi

# ---- uiautomator helpers -----------------------------------------------------
# uiautomator writes the whole tree on one long line. Every node we want to press
# is identified by a label, never by a coordinate, so the script survives RTL and
# LTR alike. `timeout` matters: on the first run the app sits on the loading
# screen whose spinner animates forever, and uiautomator dump then waits for idle
# until it gives up — silently, because of `|| return 1`. A dump that times out
# is treated like any other failure, but it no longer stalls the script for
# minutes.
dump() {
  timeout 25 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  timeout 20 adb shell cat /sdcard/ui.xml > "$TMPUI" 2>/dev/null || return 1
}

# Tap the centre of the first node that names itself `target`, as visible text or
# as a content-description. The bottom bar is hand-built and labels its tabs with
# `semantics { contentDescription = … }`, which uiautomator emits as content-desc
# and never as text — matching only `text` is why every tab tap silently missed.
tap_text() {
  local target="$1"
  dump || return 1
  local node
  node=$(grep -oE "text=\"[^\"]*\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" "$TMPUI" \
    | grep -F "text=\"${target}\"" | head -1 || true)
  if [ -z "$node" ]; then
    node=$(grep -oE "content-desc=\"[^\"]*\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" "$TMPUI" \
      | grep -F "content-desc=\"${target}\"" | head -1 || true)
  fi
  if [ -z "$node" ]; then return 1; fi
  # Bounds are "[x1,y1][x2,y2]". Deleting the brackets with tr would fuse the
  # two pairs into one number (1734 and 583 become 1734583) and the tap lands
  # at half a million pixels off screen — which is exactly what the first runs
  # did, silently, on every screen.
  local bounds
  bounds=$(echo "$node" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  local x1 y1 x2 y2 cx cy
  if [[ "$bounds" =~ \[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\] ]]; then
    x1=${BASH_REMATCH[1]}
    y1=${BASH_REMATCH[2]}
    x2=${BASH_REMATCH[3]}
    y2=${BASH_REMATCH[4]}
  else
    return 1
  fi
  cx=$(( (x1 + x2) / 2 ))
  cy=$(( (y1 + y2) / 2 ))
  adb shell input tap "$cx" "$cy"
  echo "tapped '$target' at $cx,$cy"
  sleep 3
}

# True when the bottom bar is on screen, i.e. onboarding is gone. Matches the
# full tab labels in both languages (the app's default is Arabic). Operates on
# the most recent dump; callers that need a fresh tree call dump() first.
main_visible() {
  [ -f "$TMPUI" ] || return 1
  # Require three tab labels at once. A single-label match is a false positive:
  # onboarding page 4's body says «تبويب العروض», and that one word used to end
  # dismissal there, leaving every frame a picture of the pager (run 48253323690:
  # identical 01/02 frames were both onboarding page 4).
  local hits=0
  for label in 'اليوم' 'الأسبوع' 'المحلات' 'السجل' 'العروض' "Aujourd" "Semaine" "Commerces" "Historique"; do
    if grep -Fq "$label" "$TMPUI"; then hits=$((hits + 1)); fi
  done
  [ "$hits" -ge 3 ]
}

# True when any onboarding control is on screen. Same dump convention.
onboard_visible() {
  [ -f "$TMPUI" ] || return 1
  for label in 'التالي' 'Suivant' 'ابدأ' 'Commencer' 'تخطي' 'Passer'; do
    grep -Fq "$label" "$TMPUI" && return 0
  done
  return 1
}

# Fail loudly with evidence: whoever looks at the artifact can see exactly which
# screen the emulator was stuck on, instead of guessing again.
die_with_evidence() {
  local name="$1"
  echo "::error::$name"
  adb shell screencap -p /sdcard/debug-frame.png >/dev/null 2>&1 || true
  adb pull /sdcard/debug-frame.png "$OUT/debug-frame.png" >/dev/null 2>&1 || true
  if [ -f "$TMPUI" ]; then cp "$TMPUI" "$OUT/debug-ui.xml"; fi
  adb logcat -d -t 400 > "$OUT/debug-logcat.txt" 2>/dev/null || true
  ls -la "$OUT"
  exit 1
}

# ---- bring the app to the main screen ----------------------------------------
# The first run of a fresh install shows the pager first; the primary button
# changes from «التالي / Suivant» to «ابدأ / Commencer» on the last page, and
# that last one is what really leaves. The loading screen (an infinite spinner)
# can appear beforehand — uiautomator dump waits for idle and a spinner never
# idles, so while it is up every dump burns its full timeout. The loop therefore
# dumps at most once per step, and only retries slowly while nothing recognises
# the screen.
# A coordinate tap on the pager only moves it a page — which is how the first
# capture attempt ended up still showing onboarding, only on page 3.
dismiss_onboarding() {
  local tries=0
  while [ "$tries" -lt 30 ]; do
    tries=$((tries + 1))
    if ! dump; then
      # Spinner (or boot) keeping uiautomator from idle; give it a moment.
      sleep 3
      continue
    fi
    if main_visible; then return 0; fi
    if onboard_visible; then
      for btn in 'ابدأ' 'Commencer' 'التالي' 'Suivant' 'تخطي' 'Passer'; do
        if tap_text "$btn" >/dev/null 2>&1; then break; fi
      done
      continue
    fi
    # Nobody home: launcher? stuck loading? Report what the tree shows so the
    # next cycle is not another guess.
    echo "debug: unrecognised screen (attempt $tries): $(grep -oE 'text=\"[^\"]{1,40}\"' "$TMPUI" | head -3 | tr '\n' ' ')"
    sleep 5
  done
  die_with_evidence "main screen never appeared after $tries attempts"
}

# ---- screens ----------------------------------------------------------------
shot() {
  local name="$1"
  local file="$OUT/$name.png"
  adb shell screencap -p "/sdcard/$name.png"
  adb pull "/sdcard/$name.png" "$file" >/dev/null
  adb shell rm -f "/sdcard/$name.png"
  # Fail loudly instead of shipping a wrong-sized or blank frame. Size comes from
  # the PNG header; PIL is not installed on the runner, so no image library.
  python3 - "$file" "$PREV_MD5" <<'PY'
import hashlib
import struct
import sys

p, prev = sys.argv[1], sys.argv[2]
with open(p, "rb") as f:
    head = f.read(26)
if head[:8] != b"\x89PNG\r\n\x1a\n":
    sys.exit(f"{p}: not a PNG")
w, h = struct.unpack(">II", head[16:24])
if w != 1080 or h != 1920:
    sys.exit(f"{p}: {w}x{h}, want exactly 1080x1920")
size = __import__("os").path.getsize(p)
if size < 20000:
    sys.exit(f"{p}: only {size} bytes, almost certainly a blank frame")
digest = hashlib.md5(open(p, "rb").read()).hexdigest()
if digest == prev:
    # Two identical frames mean a tab never opened. Shipping five pictures of
    # one screen is worse than failing the job.
    sys.exit(f"{p}: identical to the previous frame — a tab did not open")
print(f"{p}: {w}x{h} {size // 1024} KB ok ({digest[:8]})")
PY
  PREV_MD5=$(python3 -c "import hashlib;print(hashlib.md5(open('$file','rb').read()).hexdigest())")
}

start_app() {
  adb shell am force-stop "$PKG"
  adb shell am start -n "$PKG/dz.sntp.market.MainActivity" >/dev/null
  sleep 6
}

start_app
dismiss_onboarding

# Bottom bar: five tabs, found by their accessibility label (text or content-desc).
# Tap echoes stay in the log: they are the cheapest proof of which tab was
# pressed and where, and they once would have saved three CI cycles.
tab() {
  tap_text "$1" || tap_text "$2" || true
}

tab "اليوم" "Aujourd'hui"
shot 01-today

tab "الأسبوع" "Semaine"
shot 02-week

tab "المحلات" "Commerces"
shot 03-shops

tab "السجل" "Historique"
shot 04-history

# Offers is optional: it shows the paid state unless a campaign is live, and an
# empty offers frame is a perfectly honest listing.
if [ "${INCLUDE_OFFERS:-false}" = "true" ]; then
  tab "العروض" "Offres"
  shot 05-offers
fi

# Settings: the gear carries a content-desc, so find it instead of guessing that
# a start-corner coordinate stays put across RTL and header heights.
if ! tap_text "الإعدادات" >/dev/null 2>&1 && ! tap_text "Réglages" >/dev/null 2>&1; then
  adb shell input tap $(( PW * 9 / 100 )) $(( PH * 8 / 100 ))
  sleep 3
fi
shot 06-settings

ls -la "$OUT"
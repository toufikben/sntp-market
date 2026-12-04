#!/usr/bin/env bash
# يلتقط لقطات المتجر من المحاكي بالمقاس الذي يطلبه Play.
#
# المتطلبات: adb، والتطبيق مثبّت، والجهاز 1080x1920 (16:9). إطار 19.5:9 مثل
# Pixel 5 يُرفض من Play لأن نسبة 2.17 تتجاوز سقف 2:1، فلا يكفي أن يكون عريضاً.
#
# المخرجات: store-assets/01-….png.
#
# لا يكبر أي لقطة ولا يقصّها: اللقطة تُلتقط بالمقاس الصحيح من الجهاز نفسه.
set -euo pipefail

PKG="dz.sntp.market.debug"
OUT="${OUT_DIR:-store-assets}"
mkdir -p "$OUT"

W="$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)"
PW="${W%x*}"
PH="${W#*x}"
echo "screen: $PW x $PH"
if [ "$PW" != "1080" ] || [ "$PH" != "1920" ]; then
  echo "::warning::device is ${PW}x${PH}, not 1080x1920; Play may reject the frames"
fi

# ---- uiautomator helpers -----------------------------------------------------
# Dump the view tree and tap the centre of the first node whose text matches.
# uiautomator emits one long line; grep -o pulls a node's text and bounds.
tap_text() {
  local target="$1"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null || return 1
  local node
  node=$(grep -oE 'text="[^"]*"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' /tmp/ui.xml \
    | grep "text=\"${target}\"" | head -1 || true)
  if [ -z "$node" ]; then return 1; fi
  local bounds
  bounds=$(echo "$node" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  local x1 y1 x2 y2
  x1=$(echo "$bounds" | tr -d '[]' | tr ',' ' ' | awk '{print $1}')
  y1=$(echo "$bounds" | tr -d '[]' | tr ',' ' ' | awk '{print $2}')
  x2=$(echo "$bounds" | tr -d '[]' | tr ',' ' ' | awk '{print $3}')
  y2=$(echo "$bounds" | tr -d '[]' | tr ',' ' ' | awk '{print $4}')
  local cx=$(( (x1 + x2) / 2 ))
  local cy=$(( (y1 + y2) / 2 ))
  adb shell input tap "$cx" "$cy"
  echo "tapped '$target' at $cx,$cy"
  sleep 3
}

# ---- onboarding --------------------------------------------------------------
# «تخطّي / Passer» is found by text, never by coordinate, so it works in RTL
# (top-left) and LTR (top-right) and at any size. The bottom tab bar is the only
# signal that onboarding is gone.
dismiss_onboarding() {
  for _ in $(seq 1 8); do
    if tap_text "اليوم" >/dev/null 2>&1; then return 0; fi
    if tap_text "Aujourd'hui" >/dev/null 2>&1; then return 0; fi
    tap_text "تخطي" >/dev/null 2>&1 || tap_text "Passer" >/dev/null 2>&1 || true
  done
  return 0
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
  python3 - "$file" <<'PY'
import struct
import sys

p = sys.argv[1]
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
print(f"{p}: {w}x{h} {size // 1024} KB ok")
PY
}

start_app() {
  adb shell am force-stop "$PKG"
  adb shell am start -n "$PKG/dz.sntp.market.MainActivity" >/dev/null
  sleep 6
}

start_app
dismiss_onboarding
sleep 2

# Bottom bar: five tabs. Find by label; the app is Arabic by default, and the
# French label is the fallback if the device locale ever flips.
tab() {
  if tap_text "$1" >/dev/null 2>&1; then return 0; fi
  tap_text "$2" >/dev/null 2>&1 || true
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

# Settings: the gear at the header's start corner.
adb shell input tap $(( PW * 9 / 100 )) $(( PH * 8 / 100 ))
sleep 3
shot 06-settings

ls -la "$OUT"

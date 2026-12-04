#!/usr/bin/env bash
# يلتقط لقطات المتجر من المحاكي بالمقاس الذي يطلبه Play.
#
# المتطلبات: adb، والتطبيق مثبّت بالفعل، والجهاز مضبوط على 1080x1920.
# المخرجات: store-assets/01-….png … بالاسم المرتّب.
#
# لا يكبر أي لقطة: 720x1604 مرفوضة من Play لأن نسبة العرض/الطول 2.23 تتجاوز
# سقف 2:1، فالتكبير يجعل النص ضبابياً ويظل مرفوضاً.
set -euo pipefail

PKG="dz.sntp.market.debug"
OUT="${OUT_DIR:-store-assets}"
mkdir -p "$OUT"

shot() {
  local name="$1"
  local file="$OUT/$name.png"
  adb shell screencap -p "/sdcard/$name.png"
  adb pull "/sdcard/$name.png" "$file" >/dev/null
  adb shell rm -f "/sdcard/$name.png"
  # Fail loudly instead of shipping a wrong-sized or black frame. The size comes
  # from the PNG header (bytes 16..24), so this needs no image library — PIL is
  # not installed on the runner and adding it would be another moving part.
  python3 - "$file" <<'PY'
import struct
import sys

p = sys.argv[1]
with open(p, "rb") as f:
    head = f.read(26)
if head[:8] != b"\x89PNG\r\n\x1a\n":
    sys.exit(f"{p}: not a PNG")
w, h = struct.unpack(">II", head[16:24])
if w < 1080 or h < 1920:
    sys.exit(f"{p}: {w}x{h} is below 1080x1920")
# A failed screencap still produces a valid, tiny PNG. Anything under 20 KB on a
# 1080x1920 frame is a flat colour, i.e. a black screen.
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

# The onboarding pager is four pages of the same sentence; a store listing wants
# the product, so it is dismissed once and never shown again.
#
# `onboarded` lives in DataStore, not SharedPreferences, so it cannot be written
# from adb. The pager is dismissed by tapping «تخطّي / Passer» until the bottom
# bar appears, which is the only signal that does not depend on the page count.
dismiss_onboarding() {
  for _ in $(seq 1 8); do
    if adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 &&
       adb shell cat /sdcard/ui.xml | grep -q 'tab_today'; then
      return 0
    fi
    # «تخطّي / Passer» is aligned TopEnd — the card's top-trailing corner.
    adb shell input tap 900 300 || true
    sleep 2
  done
  return 0
}

tab() {
  # Bottom bar: five evenly spaced tabs across 1080 px.
  adb shell input tap "$1" 1780
  sleep 3
}

start_app
dismiss_onboarding
sleep 2

tab 970
shot 01-today

tab 750
shot 02-week

tab 540
shot 03-shops

tab 320
shot 04-history

if [ "${INCLUDE_OFFERS:-false}" = "true" ]; then
  tab 110
  shot 05-offers
fi

# Settings: the gear at the top-start corner.
adb shell input tap 105 175
sleep 3
shot 06-settings

ls -la "$OUT"

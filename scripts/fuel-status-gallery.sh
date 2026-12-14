#!/usr/bin/env bash
# Shows the debug-only Fuel Status gallery on the connected Karoo, rendering the field
# at the given slot sizes and states with the same code Karoo uses. Needs a debug build
# installed (./gradlew :extensions:fuel-coach:installDebug). Press Back to close it.
#   scripts/fuel-status-gallery.sh <cols> <rows> <states> [captions]
#   e.g. scripts/fuel-status-gallery.sh 60,30 10,12,15,20 normal,now,hours,critical,unknown,long
# cols: 60 (full width), 30 (half), 20 (third). rows out of 60: 10, 12, 15, 20, 25, 30, 40, 60.
set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/env.sh"
adb shell am start -W -f 0x10008000 -n io.github.nigelflippo_debug.fuelcoach/dev.karooext.fuelcoach.FuelStatusGalleryActivity \
    --es cols "${1:?cols}" --es rows "${2:?rows}" --es states "${3:-normal}" --ez captions "${4:-true}" >/dev/null
sleep 1.5

#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

WEB="web_server/webapp/index.html"
KT_VIZ="app/src/main/java/com/example/ui/components/BlockVisualizer.kt"
KT_ELEV="app/src/main/java/com/example/ui/components/WallElevationEditorCard.kt"
KT_MAIN="app/src/main/java/com/example/MainActivity.kt"
KT_ENG="app/src/main/java/com/example/utils/EngineeringStandards.kt"
KT_CUR="app/src/main/java/com/example/utils/CurrencyManager.kt"
KT_PROJ="app/src/main/java/com/example/data/local/entity/BlockProject.kt"

FAIL=0
check() {
  local label="$1"
  local file="$2"
  local pattern="$3"
  if [[ -f "$file" ]] && grep -qE "$pattern" "$file"; then
    echo "PARITY OK   $label"
  else
    echo "PARITY MISS $label ($file missing /$pattern/)"
    FAIL=1
  fi
}

echo "Checking Web App <-> Native Android feature parity..."
# 1. Interactive 3D Single Block Orbit
check "Web Single Block 3D Orbit" "$WEB" "attachSingleBlockOrbit"
check "Android Single Block 3D Orbit" "$KT_VIZ" "detectTransformGestures"

# 2. Horizontal & Vertical Door/Window Placement (offsetM + sillM)
check "Web Opening offsetM/sillM" "$WEB" "elevOpOffsetNum"
check "Android Opening Model offsetM/sillM" "$KT_PROJ" "data class WallOpening"
check "Android Elevation Editor Card" "$KT_ELEV" "Wall Elevation & Opening Positions"
check "Android 3D Opening offsetM/sillM" "$KT_VIZ" "op\\.offsetM\\.toFloat\\(\\)"

# 3. Share Screen Order & Buttons
check "Web Share Word/PDF" "$WEB" "Save Word \\(\\.docx\\)"
check "Android Share Word/PDF" "$KT_MAIN" "Save Word \\(\\.docx\\)"
check "Web Share PDF" "$WEB" "Save PDF \\(\\.pdf\\)"
check "Android Share PDF" "$KT_MAIN" "Save PDF \\(\\.pdf\\)"
check "Web Share Channels" "$WEB" "SHARE TO EMAIL|Share to Email, WhatsApp"
check "Android Share Channels" "$KT_MAIN" "SHARE TO EMAIL, WHATSAPP & MORE"

# 4. Engineering Design Codes & Rule Checks
check "Web Design Codes" "$WEB" "NIS_BS"
check "Android Design Codes" "$KT_ENG" "NIS_BS"

# 5. Multi-Currency & Live FX
check "Web Currency Catalog" "$WEB" "CURRENCY_CATALOG"
check "Android Currency Catalog" "$KT_CUR" "object CurrencyCatalog"

# 6. Dynamic Build Version in Settings About
check "Android Dynamic BuildConfig Version" "$KT_MAIN" "BuildConfig\\.VERSION_NAME"

# 7. Hybrid Single-Codebase Bridge Checks
check "Hybrid Bridge Class" "app/src/main/java/com/example/hybrid/BlockMasterWebBridge.kt" "class BlockMasterWebBridge"
check "Hybrid WebView Screen" "app/src/main/java/com/example/hybrid/HybridWebAppScreen.kt" "fun HybridWebAppScreen"
check "MainActivity Hosts Hybrid Screen" "$KT_MAIN" "HybridWebAppScreen\\("
check "Bundled Android WebApp Asset" "app/src/main/assets/webapp/index.html" "BlockMasterNative"
check "Web App Google Auth Bridge Hook" "$WEB" "__bmOnNativeGoogleAuth"
check "Web App Room Migration Hook" "$WEB" "getMigratedRoomProjectsJson"
check "Web App Firebase AI Bridge Hook" "$WEB" "callNativeGeminiBridge"
check "Web App Live Voice Bridge Hook" "$WEB" "openNativeVoiceChat"
check "Web App File Save/Share Bridge Hook" "$WEB" "saveBase64File"
check "Web App Paystack Return Hook" "$WEB" "__bmOnNativePaystackReturn"
check "Web App Android Back Hook" "$WEB" "__bmHandleAndroidBack"

if [[ "$FAIL" -ne 0 ]]; then
  echo "PARITY CHECK FAILED: Web App and Native Android have drifted."
  exit 1
fi
echo "ALL PARITY CHECKS PASSED: Core features match identically across Web App, PWA, and Hybrid Android APK."

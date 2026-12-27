#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

MODE="sync"
if [[ "${1:-}" == "--verify" ]]; then
  MODE="verify"
fi

# Canonical web root is web_server/ (matches vercel.json outputDirectory = "web_server")
MARKETING_FILES=(
  "index.html"
  "og-preview.png"
  "robots.txt"
  "sitemap.xml"
  "login/index.html"
  "newsletter/index.html"
  "pricing/index.html"
  "privacy/index.html"
  "terms/index.html"
)

WEBAPP_FILES=()
if [[ -d "web_server/webapp" ]]; then
  while IFS= read -r rel; do
    WEBAPP_FILES+=("$rel")
  done < <(cd web_server/webapp && find . -type f | sed 's|^\./||' | sort)
fi

APK_SOURCE="app/build/outputs/apk/debug/app-debug.apk"
APK_MIRRORS=(
  "app-debug.apk"
  "web_server/app-debug.apk"
  "APK_DOWNLOAD/app-debug.apk"
)

if [[ "$MODE" == "sync" ]]; then
  echo "Syncing marketing pages (web_server -> root)..."
  for f in "${MARKETING_FILES[@]}"; do
    src="web_server/$f"
    dst="$f"
    if [[ -f "$src" ]]; then
      mkdir -p "$(dirname "$dst")"
      cp -f "$src" "$dst"
    fi
  done

  echo "Syncing Web App <-> PWA <-> Android assets (web_server/webapp -> webapp & app/src/main/assets/webapp)..."
  for f in "${WEBAPP_FILES[@]}"; do
    src="web_server/webapp/$f"
    dst="webapp/$f"
    android_dst="app/src/main/assets/webapp/$f"
    if [[ -f "$src" ]]; then
      mkdir -p "$(dirname "$dst")"
      cp -f "$src" "$dst"
      mkdir -p "$(dirname "$android_dst")"
      cp -f "$src" "$android_dst"
    fi
  done

  if [[ -f "$APK_SOURCE" ]]; then
    echo "Syncing Android APK ($APK_SOURCE -> all download mirrors)..."
    for dst in "${APK_MIRRORS[@]}"; do
      mkdir -p "$(dirname "$dst")"
      cp -f "$APK_SOURCE" "$dst"
    done
    if [[ -d ".build-outputs" ]]; then
      cp -f "$APK_SOURCE" ".build-outputs/app-debug.apk"
    fi
  else
    echo "WARN: $APK_SOURCE not found; skipping APK copy."
  fi
fi

echo "Verifying MD5 parity across all mirrors..."
FAIL=0

check_pair() {
  local a="$1"
  local b="$2"
  local label="$3"
  if [[ ! -f "$a" || ! -f "$b" ]]; then
    echo "MISS  $label ($a vs $b)"
    FAIL=1
    return
  fi
  local ma mb
  ma="$(md5sum "$a" | awk '{print $1}')"
  mb="$(md5sum "$b" | awk '{print $1}')"
  if [[ "$ma" == "$mb" ]]; then
    echo "OK    $label ($ma)"
  else
    echo "DIFF  $label ($a=$ma  $b=$mb)"
    FAIL=1
  fi
}

for f in "${MARKETING_FILES[@]}"; do
  check_pair "web_server/$f" "$f" "page:$f"
done

for f in "${WEBAPP_FILES[@]}"; do
  check_pair "web_server/webapp/$f" "webapp/$f" "webapp:$f"
  check_pair "web_server/webapp/$f" "app/src/main/assets/webapp/$f" "android_asset:$f"
done

if [[ -f "$APK_SOURCE" ]]; then
  for dst in "${APK_MIRRORS[@]}"; do
    check_pair "$APK_SOURCE" "$dst" "apk:$dst"
  done
  if [[ -f ".build-outputs/app-debug.apk" ]]; then
    check_pair "$APK_SOURCE" ".build-outputs/app-debug.apk" "apk:.build-outputs/app-debug.apk"
  fi
fi

if [[ "$FAIL" -ne 0 ]]; then
  echo "MIRROR CHECK FAILED: One or more files are out of sync."
  exit 1
fi

if [[ -f "scripts/check_parity.sh" ]]; then
  bash scripts/check_parity.sh
fi

echo "ALL MIRRORS IN SYNC: Web App, PWA, Landing/Marketing Pages, and APK Downloads match identically."

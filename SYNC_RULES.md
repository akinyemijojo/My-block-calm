# Block Master — Permanent Mirror & Sync Rule

All three distribution surfaces must **always** stay byte-for-byte in sync:

1. **Web App (Vercel output):** `web_server/webapp/*` and marketing pages `web_server/*`
2. **PWA (root mirror):** `webapp/*` and root marketing pages (`index.html`, `login/`, `pricing/`, `newsletter/`, `privacy/`, `terms/`, `og-preview.png`, `robots.txt`, `sitemap.xml`)
3. **Android Download APK:**
   - Source build: `app/build/outputs/apk/debug/app-debug.apk`
   - Root download copy: `app-debug.apk`
   - Web/Vercel download copy: `web_server/app-debug.apk`
   - Local server download copy: `APK_DOWNLOAD/app-debug.apk`
   - Platform output copy: `.build-outputs/app-debug.apk`

## Automatic Safeguards Installed

- **Gradle auto-sync (`app/build.gradle.kts`):** Running `./gradlew :app:assembleDebug` automatically runs `syncDebugApkMirrors` afterward, copying the freshly compiled APK to `app-debug.apk`, `web_server/app-debug.apk`, and `APK_DOWNLOAD/app-debug.apk`.
- **Single-command mirror & verify (`scripts/sync_all.sh`):**
  - Sync everything: `bash scripts/sync_all.sh`
  - Verify MD5 parity only: `bash scripts/sync_all.sh --verify`
- **Freshness headers (`vercel.json`):** `/app-debug.apk`, `/BlockMaster.apk`, `/webapp/sw.js`, and `/webapp/index.html` send `Cache-Control: no-cache, no-store, must-revalidate` so browsers/CDNs do not serve stale APKs or stale PWA shells after deployment.

## Workflow on Every Update

1. Make feature changes in **both** the Web App/PWA (`web_server/webapp/*`, bumping `CACHE_NAME` in `sw.js`) **and** native Android (`app/src/...`, bumping `versionCode` / `versionName` in `app/build.gradle.kts`).
2. Rebuild Android APK: `./gradlew :app:assembleDebug` (automatically mirrors the APK).
3. Run `bash scripts/sync_all.sh` (automatically mirrors Web App ↔ PWA + pages and verifies MD5 parity across every file and APK).
4. Push/redeploy to Vercel so the live domain serves the exact same updated Web App, PWA, and APK download.

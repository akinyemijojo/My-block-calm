# Block Master by AJO — Release & GitHub Commit Summary

**Updated:** December 13, 2026  
**Targets Ready to Commit:** Android App (`app/`, synced APKs) + Landing Page (`web_server/index.html`, `index.html`)

---

## 1. Android App Updates (`app/`)

- **Neat Report Formatting & Share Options (`MainActivity.kt`, `app/src/main/java/com/example/utils/ReportExportUtils.kt`):**
  - Cleaned up and structured the saved calculation & Naira BOQ report format so quantities, block sizes, cement/sand mortar breakdown, wastage buffers, and totals read clearly.
  - Added **Email** among the top sharing options alongside **WhatsApp**, plus direct **PDF (`.pdf`)** and **Word (`.docx`)** export & share support.
- **Faster, Audible Live AI Voice with Male / Female Choice (`app/src/main/java/com/example/ui/screens/LiveVoiceChatOverlay.kt` & ViewModel):**
  - Added a clear **Male / Female AI Voice** selector for Live Voice Chat with tuned audible speech parameters.
  - Sped up speech recognition and response turnaround for much faster hands-free back-and-forth conversations.
- **WhatsApp-Style Voice Notes in AI Chat (`app/src/main/java/com/example/ui/screens/BlockMasterAiScreen.kt`):**
  - Added a workable microphone button inside BlockMaster AI chat to record and send voice notes (separate from hands-free Live Voice Chat) that the AI understands and replies to.
- **UI/UX Polish & Synced APK Builds:**
  - Improved visual contrast, responsiveness, and overall screen smoothness in `MainActivity.kt`.
  - Built and synced identical debug APKs across all distribution paths (`app-debug.apk`, `web_server/app-debug.apk`, `APK_DOWNLOAD/app-debug.apk`, and `app/build/outputs/apk/debug/app-debug.apk`).

---

## 2. Landing Page Updates (`web_server/index.html` & `index.html`)

- **App-Accurate Interactive 3D CAD Preview (`1. 3D View`):**
  - Recreated the Android app's dark `#0F172A` 3D CAD visualizer on HTML5 Canvas: cyan floor grid, concrete slab footprint, emerald corner columns, depth-sorted staggered hollow blocks, amber door/window frames, AutoCAD X/Y/Z axis compass, and dual-core Single Block 3D mode.
  - Interactive controls: drag to orbit 360°, 2-finger pinch or `+ / - / Reset` buttons to zoom, **3D Iso / Top Plan / Front / Spinning** presets with active highlights, **3D Frame / Single Wall / Single Block** and **9" / 6" / 4"** switches, and a live **Wall Length (5m–25m)** slider synced with block counts and BOQ tabs.
- **Waitlist & Support Updates:**
  - Reordered **Join Early Access & Updates** toggle so **Email Address** appears on the **left** (default) and **WhatsApp Number** on the **right**.
  - Kept **WhatsApp Support & Subscription Help** routing directly to your WhatsApp (`https://wa.me/2349018028139...`) without displaying the phone number in page text.
  - Added multi-platform sharing buttons (WhatsApp, X, Facebook, LinkedIn, Telegram, Email, Copy Link, and native Share).
  - Removed Civil/Construction Engineering and LASUSTECH references from the **Created by AJO Studio** bio.
- **Smoother & Faster UI/UX:**
  - Upgraded navbar spacing & section scroll offsets, tabular numbers (preventing slider number jitter), feature card icons, smooth CSS grid FAQ accordions, accessible focus/ARIA states, faster scroll-reveal transitions, and automatic off-screen 3D loop pausing to keep scrolling smooth on mobile and desktop.
- **Dual-Host Sync:**
  - `web_server/index.html` (Vercel output directory) and root `index.html` (GitHub Pages) are kept byte-for-byte identical.

---

## 3. Ready-to-Run GitHub Commit Checklist

When pushing to GitHub (either via AI Studio **Push to GitHub** or local Git):

```bash
git add .
git commit -m "Upgrade landing 3D preview & UX, add Email/PDF/Word BOQ share, voice notes, and fast M/F Live Voice"
git push origin main
```

Both **GitHub Pages** (`index.html`) and **Vercel** (`vercel.json` -> `web_server/`) will auto-deploy once pushed.

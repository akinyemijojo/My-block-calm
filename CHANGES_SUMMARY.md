# Block Master by AJO — Release & GitHub Commit Summary

**Updated:** December 15, 2026  
**Targets Ready to Commit:** Android App (`app/`, synced APKs) + Landing Page (`web_server/index.html`, `index.html`) + Web App / PWA (`web_server/webapp/`, `webapp/`, `vercel.json`)

---

## 0. New: Block Master Web App / PWA (iPhone, iPad, Mac, Windows & Browser)

- **Full-Feature Web App / PWA (`web_server/webapp/` mirrored to `webapp/`):**
  - Reproduces the Android app faithfully in the browser: Splash (`from AJO`), Google & Email Sign-In/Verification, Welcome Plans modal, Dashboard saved projects, Calculator (`9"`, `6"`, `4"` & custom mm, multiple walls & per-wall openings), interactive Single Block & 3D CAD Wall Visualizer, Naira BOQ Estimate, multi-project Share (`WhatsApp`, `Email`, `X Post`, `Instagram`, downloadable `.pdf` & `.docx`), `BlockMaster AI` (2048px high-res drawing images & up to 12 MB architectural PDF sheets, WhatsApp-style voice notes, Pro 2D-to-3D plan sync supporting up to 60 deduplicated walls), `Live Voice` (Male/Female AI voices), `Civil Handbook`, `OPay Pro Paywall` (AES-256-GCM encrypted sync), and Admin/Broadcast tools.
  - Fixed the `No. of Walls` calculator input so it defaults to `1` while allowing full deletion/editing without snapping back or appending extra digits, and added per-wall **Door W / Door H** (default `0.9m × 2.1m`) and **Window W / Window H** (default `1.2m × 1.2m`) dimensions synced with metrics and 3D CAD cutouts.
  - Added editable **Cement : Sharp Sand** mix ratio inputs (`1:5`, `1:6`, `1:7`, `1:8` presets or custom ratio by volume) and a **Sandcrete Block Molding Materials (By Volume)** calculation card on the Calculation page using Nigeria NIS 87 standards (hollow-core net solid volume, `1.25` dry compaction factor, `1440 kg/m³` 50kg cement bag density, `1600 kg/m³` sharp sand density), flowing automatically into Complete Report Summary and exported reports without changing the Estimate page.
  - Upgraded `BlockMaster AI` drawing & calculation intelligence in both Android and PWA: replaced the picture icon with a Gemini-style **`+`** menu (**Pictures** for floor-plan photos/images + **Files** browsing all device files), added architectural PDF uploads and a built-in structural software file parser (`StructuralFileParser.kt` + PWA parser supporting **ProtaStructure**, **CSC Orion**, **AutoCAD DXF/DWG**, **Revit/ArchiCAD IFC**, **ETABS/SAP2000/STAAD**, **XLSX/DOCX/CSV** quantity takeoffs), deterministic partition deduplication & opening-area validation (`AiPlanSanitizer.kt` + PWA sanitizer), and exact NIS 87 block & molding math up to 60 walls.
  - Configured with `manifest.webmanifest`, `sw.js`, `viewport-fit=cover`, `apple-mobile-web-app-capable="yes"`, and Block Master PNG icons (`icon-192.png`, `icon-512.png`, `apple-touch-icon.png`) so Android/Chrome prompts 1-click Home Screen installation and iPhone/iPad Safari guides users straight to **Share → Add to Home Screen** for full-screen standalone launch.
- **Landing Page & Vercel Routing Updates (`web_server/index.html`, `index.html`, `vercel.json`):**
  - Added clear **Open Web App (iPhone & Other Devices)** buttons in the Hero CTA row, mobile drawer, and iPhone/Desktop download guide modal pointing to `./webapp/?install=1`, plus `/app` & `/app/` redirects to `/webapp/` in `vercel.json`.
  - Audited & verified: light-mode install banner contrast, working verification-email resend, 2-finger pinch & wheel zoom on 3D CAD canvas, PDF long-line word-wrap, iOS Safari voice-note MIME & quota guards, Settings **Share App with Friends**, and XSS-safe / Firestore-rule-validated Admin actions.
- **One-Time Firebase Console Check (Required for Browser Google Sign-In):**
  - In **Firebase Console (`block-60f36`) → Authentication → Settings → Authorized domains**, ensure your live `.vercel.app` domain and `github.io` domain are listed so **Continue with Google** works smoothly in browsers.

---

## 1. Android App Updates (`app/`)

- **BlockMaster AI `+` Attachment Menu & Structural Software Reader (`BlockMasterAiScreen.kt`, `AiChatViewModel.kt`, `StructuralFileParser.kt`, `AiPlanSanitizer.kt`):**
  - Replaced the picture button with a Gemini-style **`+`** button opening **Pictures** (floor-plan photos/drawings) and **Files** (universal storage picker supporting **ProtaStructure**, **CSC Orion**, **AutoCAD DXF/DWG**, **Revit/ArchiCAD IFC**, **ETABS/SAP2000/STAAD**, **XLSX/DOCX/CSV**, and **PDF**).
  - Extracts CAD vector geometry in meters, BIM walls/openings, structural takeoff schedules, and embedded metadata into BlockMaster AI and the 3D Calculator (up to 60 deduplicated walls with exact Nigeria NIS 87 metrics).
- **Sandcrete Block Molding Calculation & Mix Ratio (`BlockProject.kt`, `AppDatabase.kt`, `BlockViewModel.kt`, `MainActivity.kt`, `ReportExportUtils.kt`):**
  - Added editable **Cement : Sharp Sand** mix ratio controls (`1:5`, `1:6`, `1:7`, `1:8` presets + custom volumetric inputs) and Nigeria NIS 87 volume-method calculations (`1440 kg/m³` cement, `1600 kg/m³` sharp sand, `1.25` compaction factor) displayed cleanly on the Calculator screen and flowing into Complete Report Summary and reports without changing the Estimate screen.
- **Per-Wall Door & Window Dimensions (`BlockProject.kt`, `BlockViewModel.kt`, `BlockVisualizer.kt`, `MainActivity.kt`):**
  - Replaced the single global once-for-all door/window dimensions section with per-wall **Door W (m)**, **Door H (m)** (`0.9 × 2.1` default), **Win W (m)**, and **Win H (m)** (`1.2 × 1.2` default) inputs inside every wall card, synced across area calculations, exports, and 3D CAD cutouts, while preserving existing wall counts/openings when editing `No. of Walls`.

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
  - `web_server/index.html` + `web_server/webapp/` (Vercel output directory) and root `index.html` + `webapp/` (GitHub Pages) are kept byte-for-byte identical.

---

## 3. Ready-to-Run GitHub Commit Checklist

When pushing to GitHub (either via AI Studio **Push to GitHub** or local Git):

```bash
git add .
git commit -m "Add full Block Master Web App/PWA for iPhone & desktop, Open Web App CTAs, and update release summary"
git push origin main
```

Both **GitHub Pages** (`index.html` + `webapp/`) and **Vercel** (`vercel.json` -> `web_server/`) will auto-deploy once pushed.


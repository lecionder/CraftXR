# CraftXR roadmap

Legend: ✅ done & verified · 🟡 done, not verified on headset · ⬜ not started

## Milestone 1 — Architecture & environment ✅ (on-device check pending)
- ✅ Toolchain survey; build via Unity 2022.3.62f3 bundled JDK 11 / SDK 34 / Gradle 7.5.1 (`tools/gradle.ps1`)
- ✅ Upstream research (Pojlib, QCXR-XR-Wrapper) and license review → `docs/THIRD_PARTY.md`
- ✅ Architecture & process model → `docs/ARCHITECTURE.md`
- ✅ Gradle multi-module project (`app`, `core`, `minecraft`, `vr`), arm64-v8a, targetSdk 34
- ✅ Core: config store, logging, crash reports, paths, launch contract (unit-tested)
- ✅ Mojang version manifest client with offline cache; curated Vivecraft-capable versions (unit-tested)
- 🟡 2D launcher panel UI (dark/purple-blue, version list, account card, PLAY, progress, settings)
- 🟡 Hybrid manifest: 2D `LauncherActivity` + immersive `GameActivity` in `:game` process
- 🟡 Developer "immersive transition test" (2D → VR → 2D)
- ✅ **Ran on Quest 3S** (Horizon OS / API 34, 2026-12-06): installs, cold start 0.8 s, 2D panel sizing OK,
  transition test enters immersive (72 Hz) and returns to the panel automatically

## Milestone 2 — Functional flatscreen launcher ✅ (on-device check pending)
- ✅ Download engine (`core.download`): parallel, `.part` resume via HTTP Range, SHA-1 + size verify,
  skip-if-valid, transient retry with backoff, prompt cancel, free-space pre-check (9 tests against a local server)
- ✅ User-facing error mapping (`core.error.UserError`): network / server / storage / corrupt / internal, retryable flag
- ✅ Instances (`minecraft.InstanceStore`): create / rename / per-instance memory / delete (with path guard),
  validation, corrupt-index recovery, schema-1 config migration
- ✅ PLAY "prepare" step downloads and verifies the per-version JSON from Mojang (metadata only, no account needed)
- 🟡 Launcher: instance list with ⋯ menu, create/rename/memory/delete dialogs, inline progress with Cancel/Retry/Details
- 🟡 Downloads screen (per-file state, bytes, attempts, errors; retry failed / cancel)
- 🟡 Diagnostics screen: launcher + game logs and crash reports; view (tail 256 KB), copy, share via FileProvider
- 🟡 Offline banner (ConnectivityManager callback); error dialogs with Retry / View log
- 🟡 Focus/hover states and ≥44dp targets for controller pointer
- ✅ Verified on Quest 3S: launcher + selection highlight, PLAY prepare (version JSON download + verify,
  status → "Metadata ready"), settings, logs viewer
- ⬜ Still to verify on device: New-instance dialog + system keyboard, ⋯ menu actions, offline banner,
  Share/Copy targets
- ⬜ Instrumented UI test (needs emulator image or device; emulator install requires approval)
- ⬜ Move downloads into a `dataSync` foreground service before M3's large asset download

## Milestone 3 — Microsoft auth & installation
- ⬜ Azure app registration for CraftXR (user action) + Mojang approval
- ⬜ Device-code OAuth → XBL → XSTS → Minecraft token; entitlement + profile; encrypted token store (Android Keystore)
- ⬜ Version JSON resolution, library/asset download with SHA-1 verification, natives rules for Android
- ⬜ Fabric loader install via meta.fabricmc.net; Vivecraft + performance mods via Modrinth API

## Milestone 4 — Java runtime
- ⬜ ARM64 JRE 17/21 download & extraction into `filesDir/runtimes`
- ⬜ `libcraftxr.so`: env setup, dlopen JRE, `JNI_CreateJavaVM` in `:game`
- ⬜ Android-patched LWJGL 3.3.x + GLFW shim (EGL surface, input)
- ⬜ GL→GLES translation layer spike (gl4es vs Mesa) — boot to title screen on headset

## Milestone 5 — Vivecraft & OpenXR
- ⬜ OpenXR loader packaging; pass `JavaVM*`/activity to Vivecraft (XR_KHR_android_create_instance)
- ⬜ Vivecraft config defaults for Quest 3S (refresh rate, render scale, seated/standing)
- ⬜ Verify supported-version list against Vivecraft releases

## Milestone 6 — Flatscreen → VR transition
- ⬜ PLAY → prepare → immersive → in-game; loading feedback during JVM boot
- ⬜ Game exit / crash → back to panel with result + crash report

## Milestone 7 — Quest 3S controllers
- ⬜ Touch Plus controller bindings via OpenXR interaction profile (`/interaction_profiles/meta/touch_controller_plus`)
- ⬜ Haptics, keyboard (system keyboard overlay), hand-tracking fallback

## Milestone 8 — Performance & release
- ⬜ CPU/GPU levels (XR_FB_performance_settings), foveation (XR_FB_foveation), refresh-rate switching
- ⬜ Memory tuning (GC flags, heap vs Quest 3S 8 GB), thermal testing, release signing

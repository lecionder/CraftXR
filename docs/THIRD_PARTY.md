# Third-party code, references & license obligations

CraftXR currently contains **no code copied from upstream projects**. Upstream repositories are
cloned read-only into `upstream/` (git-ignored) for architectural reference.

| Project | License | Used how | Obligations if code is reused |
|---|---|---|---|
| [Pojlib](https://github.com/QuestCraftPlusPlus/Pojlib) | LGPL-3.0 | Reference: MS auth chain, installer, JRE launch, GLFW bridge | Keep headers; distribute the derived library under LGPL-3.0 with source; allow relinking; credit Pojlib & PojavLauncher |
| [QCXR-XR-Wrapper](https://github.com/QuestCraftPlusPlus/QCXR-XR-Wrapper) | LGPL-3.0 (LICENSE file; README badge says GPL-3.0 — treat as the stricter until clarified) | Reference only (Unity VR launcher UI) | Same as above; do not copy UI/branding |
| PojavLauncher (via Pojlib) | LGPL-3.0 | Not used yet | As above |
| LightThinWrapper (`libltw.so` in Pojlib) | PolyForm Shield 1.0 | **Excluded** — forbids use in competing products | Do not ship |
| OpenJDK 21 ARM64 Android build ([QuestCraftPlusPlus/android-openjdk-build-multiarch](https://github.com/QuestCraftPlusPlus/android-openjdk-build-multiarch), release `jre22-6.0.0`) | GPL-2.0 + Classpath Exception | Downloaded at runtime into app-private storage (M4); not bundled | Source link in About (`JavaRuntime.sourceUrl`) |
| [LWJGL 3](https://github.com/LWJGL/lwjgl3) 3.3.3 (commit `f0ec1437`) | BSD-3-Clause | JNI natives (`liblwjgl*.so`) built from source for Android arm64 by `tools/build-lwjgl.ps1`; unmodified LWJGL 3.3.3 jars from Maven Central ship in the APK only for the runtime self-test (the game uses Mojang's copies) | Include LWJGL's LICENSE notice |
| [libffi](https://github.com/libffi/libffi) v3.4.6 | MIT | Statically linked into `liblwjgl.so` (LWJGL's own `ffi.h`; CraftXR `fficonfig.h` for Android) | Include libffi's LICENSE notice |
| [FreeType](https://gitlab.freedesktop.org/freetype/freetype) 2.13.2 (tag `VER-2-13-2`, commit `920c5502`) | FTL (FreeType License; chosen over GPL-2.0) | Built unmodified by `tools/build-lwjgl.ps1` as `libfreetype.so` (system zlib; no bzip2/png/brotli/harfbuzz); LWJGL loads it for Minecraft's TTF fonts | FTL credit in the documentation/About: "Portions of this software are copyright © 2023 The FreeType Project (www.freetype.org). All rights reserved." |
| [OpenAL Soft](https://github.com/kcat/openal-soft) 1.23.1 (commit `d3875f33`) | LGPL-2.0-or-later | Built unmodified by `tools/build-lwjgl.ps1` as the separate `libopenal.so` (OpenSL ES backend, embedded default HRTF data, libc++ static); loaded with `dlopen` by LWJGL, so users can replace it | Keep its license text (COPYING); provide source link + commit; notice in About |
| [OpenXR loader for Android](https://github.com/KhronosGroup/OpenXR-SDK-Source) 1.1.65 (`org.khronos.openxr:openxr_loader_for_android`, Maven Central, AAR SHA-1 `b81c1049`) | Apache-2.0 OR MIT | Unmodified `libopenxr_loader.so` + headers (prefab); merges the OpenXR runtime-broker permissions/queries into the manifest | Keep its license notice (we use it under Apache-2.0) |
| [OpenComposite, QuestCraft fork](https://github.com/QuestCraftPlusPlus/OpenComposite) (branch `openxr`, commit `d24f50ae`) | **GPL-3.0-or-later** | OpenVR → OpenXR for Vivecraft. Built from source by `tools/build-opencomposite.ps1` with CraftXR's small patches (`android/native/opencomposite/patches`, GPL-3.0) and statically linked with CraftXR's glue (`android/native/opencomposite`, MIT) into `libopenvr_api.so` | **The APK containing `libopenvr_api.so` is distributed under GPL-3.0 terms** (see below): keep license texts, offer the complete corresponding source (OpenComposite at the pinned commit + this repository's build script, CMake wrapper and glue), no added restrictions |
| ↳ glm (OpenComposite submodule `libs/glm`, `586a4023`) | MIT (Happy Bunny / MIT dual) | Header-only, in libopenvr_api.so | Include notice |
| ↳ OpenXR-SDK headers (submodule `libs/openxr-sdk`, `49e81bbd`) | Apache-2.0 | Headers only | Include notice |
| ↳ Vulkan headers (OpenComposite `libs/vulkan`) | Apache-2.0 / MIT | Headers only | Include notice |
| LWJGL `openvr` module 3.3.3 (`liblwjgl_openvr.so`, `lwjgl-openvr` jar for the self-test) | BSD-3-Clause | Built by `tools/build-lwjgl.ps1` like the other LWJGL natives | Notice |
| GLFW API | zlib (headers only, as API reference) | `libglfw.so` is CraftXR's own implementation of the GLFW 3.4 C API (`app/src/main/jni/glfw`); no GLFW source is copied | None beyond credit |
| [MobileGlues](https://github.com/MobileGL-Dev/MobileGlues) (commit `e341beb8`) | LGPL-2.1 | Desktop OpenGL on GLES 3.2. Built from source by `tools/build-mobileglues.ps1`, shipped unmodified as the separate `libmobileglues.so` and loaded with `dlopen` (users can replace it) | Keep its license text; provide source link + commit; notice in About |
| ↳ glslang (in MobileGlues) | BSD-3-Clause / mixed (see its LICENSE.txt) | Statically linked into libmobileglues.so | Include notices |
| ↳ SPIRV-Cross | Apache-2.0 | Statically linked into libmobileglues.so | Include notice |
| ↳ cJSON, AMD FidelityFX-FSR1 | MIT | Statically linked into libmobileglues.so | Include notices |
| ↳ xxHash | BSD-2-Clause | Statically linked into libmobileglues.so | Include notice |
| ↳ flat_hash_map | BSL-1.0 | Header-only, in libmobileglues.so | Include notice |
| Vivecraft | LGPL-3.0 | Downloaded at runtime from Modrinth's CDN into the instance (not in the APK) | Per its license |
| Sodium (optional) | Polyform Shield / per release (verify) | Downloaded at runtime from Modrinth if "Performance mods" is on | Not redistributed by CraftXR |
| ZXing core | Apache-2.0 | Build dependency (sign-in QR code) | Notice in About |
| Fabric loader | Apache-2.0 | Downloaded at runtime | Notice |
| AndroidX / Material Components / Gson | Apache-2.0 | Build dependencies | Notice in About (M2) |

## Minecraft
CraftXR never redistributes Minecraft. Game files are downloaded from Mojang's servers only for a
signed-in account that owns Minecraft: Java Edition. "Minecraft" is a trademark of Mojang Studios;
CraftXR is not affiliated with Mojang or Microsoft.

## CraftXR's own license
CraftXR's own code is MIT (`LICENSE`). MIT is GPL-compatible, so it can be combined with GPL-3.0 code.

### GPL-3.0 and the APK (since M5)
`libopenvr_api.so` contains OpenComposite (GPL-3.0-or-later). The owner chose this path on 2026-12-06.
As a result, **any APK that includes `libopenvr_api.so` is conveyed under GPL-3.0 terms as a whole**:
- Recipients get the complete corresponding source. That means this repository at the matching commit
  (including `tools/*.ps1`, `android/native/*` and the glue) plus the pinned upstream sources the
  scripts fetch. Publish it next to every APK release.
- Keep all license texts (GPL-3.0, LGPL, Apache-2.0, MIT, FTL) available in the app's About/licenses
  screen and in the release.
- No extra restrictions on recipients (no DRM or terms that conflict with GPL-3.0).
- Files written by CraftXR stay MIT and can be reused under MIT outside this combination.

Without `libopenvr_api.so` (for example, a build that skips `tools/build-opencomposite.ps1`), the APK
has no GPL-3.0 component.

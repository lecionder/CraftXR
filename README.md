# CraftXR

A standalone VR launcher for Meta Quest headsets (developed on **Meta Quest 3S**). A 2D launcher panel
handles sign-in, version selection and settings; PLAY hands off to an immersive OpenXR session running
Minecraft: Java Edition + Fabric + Vivecraft on the headset. No PC is needed at runtime.

- Signs players in with their Microsoft account (device code flow) to verify they own Minecraft: Java Edition.
- Downloads game files directly from Mojang's official servers only.
- Launches the game with Fabric and Vivecraft.
- Does not redistribute any game files and does not bypass ownership checks.

Status: **early development (Milestone 4)**. Not playable yet. On the Quest 3S the Java 21 runtime,
desktop OpenGL (MobileGlues), LWJGL 3.3.3 with CraftXR's GLFW, FreeType and OpenAL already pass the
built-in self-test. See `docs/ROADMAP.md`.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/gradle.ps1 test assembleDebug
```

Sign-in needs a Mojang-approved Azure app ID of your own; see `docs/MICROSOFT_AUTH.md`.

## License

CraftXR's own code is under the MIT License (`LICENSE`). Third-party components keep their own
licenses (for example MobileGlues and OpenAL Soft are LGPL and ship as separate, replaceable
libraries). VR uses OpenComposite (GPL-3.0) inside `libopenvr_api.so`, so **APK builds that include
it are distributed under GPL-3.0 terms**, with the full source in this repository and the pinned
upstream sources; see `docs/THIRD_PARTY.md`.

Not affiliated with Mojang Studios or Microsoft. No game files are included; you need a Microsoft
account that owns Minecraft: Java Edition.

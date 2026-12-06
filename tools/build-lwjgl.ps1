<#
.SYNOPSIS
  Builds the LWJGL 3.3.3 JNI natives Minecraft 1.21.x needs (liblwjgl, liblwjgl_opengl,
  liblwjgl_stb, liblwjgl_tinyfd, liblwjgl_openvr) for Android arm64, with libffi 3.4.6 linked statically.
  Sources are pinned and cloned into upstream/ (git-ignored); the CMake project is
  android/native/lwjgl. Also builds the libraries LWJGL dlopen()s for fonts and audio:
  FreeType 2.13.2 (libfreetype.so) and OpenAL Soft 1.23.1 with OpenSL ES output (libopenal.so),
  using their upstream CMake projects. Stripped output goes to android/native-out/arm64-v8a (git-ignored).

  LWJGL: BSD-3-Clause. libffi: MIT. FreeType: FTL. OpenAL Soft: LGPL-2.0-or-later (separate .so).
  Minecraft's own LWJGL jars are used unchanged.
  Needs tools/fetch-toolchain.ps1 first.

.EXAMPLE
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-lwjgl.ps1
#>
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path (Join-Path $PSScriptRoot '..')
$tc = Join-Path $repo 'android\.toolchain'
$cmake = Join-Path $tc 'cmake-4.5.1\bin\cmake.exe'
$ninja = Join-Path $tc 'ninja-1.13.2\ninja.exe'
$ndk = Join-Path $tc 'ndk-r27d'
foreach ($p in @($cmake, $ninja, $ndk)) { if (-not (Test-Path $p)) { throw "Missing $p - run tools/fetch-toolchain.ps1" } }

function Get-Pinned([string]$url, [string]$tag, [string]$commit, [string]$dir) {
    if (-not (Test-Path $dir)) {
        & git clone --quiet --depth 1 --branch $tag $url $dir
        if ($LASTEXITCODE -ne 0) { throw "clone $url failed" }
    }
    $head = (& git -C $dir rev-parse HEAD).Trim()
    if ($head -ne $commit) { throw "$dir is at $head, expected $commit ($tag)" }
}
$lwjgl = Join-Path $repo 'upstream\lwjgl3'
$ffi = Join-Path $repo 'upstream\libffi'
Get-Pinned 'https://github.com/LWJGL/lwjgl3.git' '3.3.3' 'f0ec1437a6149dae00eaa27c47268e5e4efb129f' $lwjgl
Get-Pinned 'https://github.com/libffi/libffi.git' 'v3.4.6' '3d0ce1e6fcf19f853894862abcbac0ae78a7be60' $ffi

$build = Join-Path $repo 'upstream\lwjgl-build'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
& $cmake -S (Join-Path $repo 'android\native\lwjgl') -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$ndk\build\cmake\android.toolchain.cmake" '-DANDROID_ABI=arm64-v8a' `
    '-DANDROID_PLATFORM=android-32' '-DCMAKE_BUILD_TYPE=Release' "-DLWJGL_SRC=$lwjgl" "-DLIBFFI_SRC=$ffi"
if ($LASTEXITCODE -ne 0) { throw 'configure failed' }
& $cmake --build $build -j 8
if ($LASTEXITCODE -ne 0) { throw 'build failed' }

$out = Join-Path $repo 'android\native-out\arm64-v8a'
New-Item -ItemType Directory -Force $out | Out-Null
$strip = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-strip.exe'
foreach ($lib in @('liblwjgl.so', 'liblwjgl_opengl.so', 'liblwjgl_stb.so', 'liblwjgl_tinyfd.so', 'liblwjgl_openvr.so')) {
    & $strip --strip-unneeded -o (Join-Path $out $lib) (Join-Path $build $lib)
    if ($LASTEXITCODE -ne 0) { throw "strip $lib failed" }
}

# --- Dynamic libraries LWJGL dlopen()s: FreeType (fonts) and OpenAL Soft (audio) -------------------
# Same versions LWJGL 3.3.3 ships for desktop; built with their own upstream CMake projects.
$freetype = Join-Path $repo 'upstream\freetype'
$openal = Join-Path $repo 'upstream\openal-soft'
Get-Pinned 'https://github.com/freetype/freetype.git' 'VER-2-13-2' '920c5502cc3ddda88f6c7d85ee834ac611bb11cc' $freetype
Get-Pinned 'https://github.com/kcat/openal-soft.git' '1.23.1' 'd3875f333fb6abe2f39d82caca329414871ae53b' $openal

$common = @('-G', 'Ninja', "-DCMAKE_MAKE_PROGRAM=$ninja", "-DCMAKE_TOOLCHAIN_FILE=$ndk\build\cmake\android.toolchain.cmake",
    '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-32', '-DCMAKE_BUILD_TYPE=Release', '-DCMAKE_POLICY_VERSION_MINIMUM=3.5')

# FreeType 2.13.2 (FTL or GPL-2.0, we use FTL): system zlib (gzip'd fonts); no bzip2/png/brotli/harfbuzz.
$ftBuild = Join-Path $repo 'upstream\freetype-build'
if (Test-Path $ftBuild) { Remove-Item -Recurse -Force $ftBuild }
& $cmake -S $freetype -B $ftBuild @common '-DBUILD_SHARED_LIBS=ON' '-DFT_REQUIRE_ZLIB=ON' '-DFT_DISABLE_BZIP2=ON' `
    '-DFT_DISABLE_PNG=ON' '-DFT_DISABLE_HARFBUZZ=ON' '-DFT_DISABLE_BROTLI=ON'
if ($LASTEXITCODE -ne 0) { throw 'freetype configure failed' }
& $cmake --build $ftBuild -j 8
if ($LASTEXITCODE -ne 0) { throw 'freetype build failed' }

# OpenAL Soft 1.23.1 (LGPL-2.0+): OpenSL ES output on Android, libc++ linked statically.
$alBuild = Join-Path $repo 'upstream\openal-build'
if (Test-Path $alBuild) { Remove-Item -Recurse -Force $alBuild }
& $cmake -S $openal -B $alBuild @common '-DANDROID_STL=c++_static' '-DALSOFT_UTILS=OFF' '-DALSOFT_EXAMPLES=OFF' `
    '-DALSOFT_TESTS=OFF' '-DALSOFT_INSTALL=OFF' '-DALSOFT_BACKEND_OPENSL=ON' '-DALSOFT_REQUIRE_OPENSL=ON' `
    '-DALSOFT_BACKEND_WAVE=ON' '-DALSOFT_EMBED_HRTF_DATA=ON'
if ($LASTEXITCODE -ne 0) { throw 'openal configure failed' }
& $cmake --build $alBuild -j 8
if ($LASTEXITCODE -ne 0) { throw 'openal build failed' }

foreach ($pair in @(@($ftBuild, 'libfreetype.so'), @($alBuild, 'libopenal.so'))) {
    $src = Join-Path $pair[0] $pair[1]
    if (-not (Test-Path $src)) { throw "missing $src" }
    & $strip --strip-unneeded -o (Join-Path $out $pair[1]) $src
    if ($LASTEXITCODE -ne 0) { throw "strip $($pair[1]) failed" }
}
Set-Content (Join-Path $out 'lwjgl.version') ('3.3.3 f0ec1437a6149dae00eaa27c47268e5e4efb129f; libffi v3.4.6; ' +
    'freetype VER-2-13-2 920c5502; openal-soft 1.23.1 d3875f33')
Write-Host 'LWJGL natives ->' $out

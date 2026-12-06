<#
.SYNOPSIS
  Builds MobileGlues (LGPL-2.1, https://github.com/MobileGL-Dev/MobileGlues) for arm64-v8a and
  places the stripped libmobileglues.so in android/native-out/arm64-v8a (git-ignored), which the
  app packages as a separate shared library (dynamic linking keeps LGPL relinking possible).

  Needs tools/fetch-toolchain.ps1 first (NDK r27d, CMake, Ninja in android/.toolchain).
  Source is pinned to $Commit and cloned into upstream/MobileGlues (git-ignored).

.EXAMPLE
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-mobileglues.ps1
#>
$ErrorActionPreference = 'Stop'
$Commit = 'e341beb88fea57e9e4153d36efa0ba1333f77dc0'   # MobileGlues main, 2026-12-05
$repo = Resolve-Path (Join-Path $PSScriptRoot '..')
$tc = Join-Path $repo 'android\.toolchain'
$cmake = Join-Path $tc 'cmake-4.5.1\bin\cmake.exe'
$ninja = Join-Path $tc 'ninja-1.13.2\ninja.exe'
$ndk = Join-Path $tc 'ndk-r27d'
foreach ($p in @($cmake, $ninja, $ndk)) { if (-not (Test-Path $p)) { throw "Missing $p - run tools/fetch-toolchain.ps1" } }

$src = Join-Path $repo 'upstream\MobileGlues'
if (-not (Test-Path $src)) {
    & git clone https://github.com/MobileGL-Dev/MobileGlues.git $src
    if ($LASTEXITCODE -ne 0) { throw 'clone failed' }
}
& git -C $src fetch --quiet origin $Commit
& git -C $src checkout --quiet $Commit
if ($LASTEXITCODE -ne 0) { throw "checkout $Commit failed" }
# perfetto is only used for profiling builds (PROFILING OFF) and is very large: skip it.
& git -C $src submodule update --init --depth 1 MobileGlues-cpp/3rdparty/xxhash MobileGlues-cpp/3rdparty/glslang `
    MobileGlues-cpp/3rdparty/SPIRV-Cross MobileGlues-cpp/include/ska
if ($LASTEXITCODE -ne 0) { throw 'submodule update failed' }

$build = Join-Path $src 'build-arm64'
if (Test-Path (Join-Path $build 'CMakeCache.txt')) { Remove-Item -Recurse -Force $build }  # clean, reproducible
& $cmake -S (Join-Path $src 'MobileGlues-cpp') -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$ndk\build\cmake\android.toolchain.cmake" '-DANDROID_ABI=arm64-v8a' `
    '-DANDROID_PLATFORM=android-32' '-DCMAKE_BUILD_TYPE=Release' '-DCMAKE_POLICY_VERSION_MINIMUM=3.5'  # quoted: PS splits "3.5"
if ($LASTEXITCODE -ne 0) { throw 'configure failed' }
& $cmake --build $build --target mobileglues -j 8
if ($LASTEXITCODE -ne 0) { throw 'build failed' }

$out = Join-Path $repo 'android\native-out\arm64-v8a'
New-Item -ItemType Directory -Force $out | Out-Null
$strip = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-strip.exe'
& $strip --strip-unneeded -o (Join-Path $out 'libmobileglues.so') (Join-Path $build 'libmobileglues.so')
if ($LASTEXITCODE -ne 0) { throw 'strip failed' }
Set-Content (Join-Path $out 'mobileglues.version') $Commit
Write-Host 'libmobileglues.so ->' $out

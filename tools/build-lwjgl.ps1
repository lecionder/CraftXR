<#
.SYNOPSIS
  Builds the LWJGL 3.3.3 JNI natives Minecraft 1.21.x needs (liblwjgl, liblwjgl_opengl,
  liblwjgl_stb, liblwjgl_tinyfd) for Android arm64, with libffi 3.4.6 linked statically.
  Sources are pinned and cloned into upstream/ (git-ignored); the CMake project is
  android/native/lwjgl. Stripped output goes to android/native-out/arm64-v8a (git-ignored).

  LWJGL: BSD-3-Clause. libffi: MIT. Minecraft's own LWJGL jars are used unchanged.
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
foreach ($lib in @('liblwjgl.so', 'liblwjgl_opengl.so', 'liblwjgl_stb.so', 'liblwjgl_tinyfd.so')) {
    & $strip --strip-unneeded -o (Join-Path $out $lib) (Join-Path $build $lib)
    if ($LASTEXITCODE -ne 0) { throw "strip $lib failed" }
}
Set-Content (Join-Path $out 'lwjgl.version') '3.3.3 f0ec1437a6149dae00eaa27c47268e5e4efb129f; libffi v3.4.6'
Write-Host 'LWJGL natives ->' $out

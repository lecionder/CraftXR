<#
.SYNOPSIS
  Builds libopenvr_api.so for Android arm64: QuestCraft's OpenComposite fork (OpenVR -> OpenXR,
  GPL-3.0-or-later, https://github.com/QuestCraftPlusPlus/OpenComposite branch "openxr") linked with
  CraftXR's host glue (android/native/opencomposite), with small CraftXR patches applied
  (android/native/opencomposite/patches). Vivecraft's OpenVR backend (LWJGL openvr) loads this library; it talks to the Quest runtime through the Khronos OpenXR loader.

  The source is pinned to $Commit and cloned into upstream/opencomposite-qc (git-ignored) with its
  glm and OpenXR-SDK submodules. libopenxr_loader.so is taken from the same SHA-1-verified Maven AAR
  the app packages, only to link against (the app ships the AAR's copy).

  LICENSE: the resulting libopenvr_api.so is GPL-3.0 - see docs/THIRD_PARTY.md for the obligations.
  Needs tools/fetch-toolchain.ps1 first, and Python 3 on PATH (OpenComposite generates headers).

.EXAMPLE
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-opencomposite.ps1
#>
$ErrorActionPreference = 'Stop'
$Commit = 'd24f50ae514565b6c8272d92d62a9f535429bd98'   # QuestCraftPlusPlus/OpenComposite, branch openxr
$LoaderVersion = '1.1.65'
$LoaderSha1 = 'b81c1049f63302428fbf473d1b310de51c32b969'
$repo = Resolve-Path (Join-Path $PSScriptRoot '..')
$tc = Join-Path $repo 'android\.toolchain'
$cmake = Join-Path $tc 'cmake-4.5.1\bin\cmake.exe'
$ninja = Join-Path $tc 'ninja-1.13.2\ninja.exe'
$ndk = Join-Path $tc 'ndk-r27d'
foreach ($p in @($cmake, $ninja, $ndk)) { if (-not (Test-Path $p)) { throw "Missing $p - run tools/fetch-toolchain.ps1" } }
$python = (Get-Command python -ErrorAction SilentlyContinue)
if (-not $python) { throw 'Python 3 is required (OpenComposite generates its OpenVR headers with it)' }

# --- OpenComposite source, pinned ------------------------------------------------------------------
$src = Join-Path $repo 'upstream\opencomposite-qc'
if (-not (Test-Path $src)) {
    & git clone --quiet --branch openxr https://github.com/QuestCraftPlusPlus/OpenComposite.git $src
    if ($LASTEXITCODE -ne 0) { throw 'clone failed' }
}
& git -C $src checkout --quiet --force $Commit
if ($LASTEXITCODE -ne 0) { & git -C $src fetch --quiet origin $Commit; & git -C $src checkout --quiet $Commit }
if ((& git -C $src rev-parse HEAD).Trim() -ne $Commit) { throw "checkout $Commit failed" }
& git -C $src submodule update --init --depth 1 libs/glm libs/openxr-sdk
if ($LASTEXITCODE -ne 0) { throw 'submodule update failed' }

# CraftXR's patches (GPL-3.0, published in android/native/opencomposite/patches) on a clean tree.
& git -C $src checkout --quiet -- .
foreach ($patch in Get-ChildItem (Join-Path $repo 'android\native\opencomposite\patches') -Filter *.patch | Sort-Object Name) {
    & git -C $src apply --whitespace=nowarn $patch.FullName
    if ($LASTEXITCODE -ne 0) { throw "patch $($patch.Name) failed" }
}

# --- OpenXR loader to link against (same artifact as app/build.gradle) -----------------------------
$loaderDir = Join-Path $repo 'upstream\openxr-loader'
$aar = Join-Path $loaderDir "openxr_loader_for_android-$LoaderVersion.aar"
if (-not (Test-Path $aar)) {
    New-Item -ItemType Directory -Force $loaderDir | Out-Null
    $url = "https://repo1.maven.org/maven2/org/khronos/openxr/openxr_loader_for_android/$LoaderVersion/openxr_loader_for_android-$LoaderVersion.aar"
    Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $aar
}
$sha = (Get-FileHash -Algorithm SHA1 $aar).Hash.ToLowerInvariant()
if ($sha -ne $LoaderSha1) { Remove-Item $aar; throw "OpenXR loader AAR SHA-1 mismatch: $sha" }
$loaderSo = Join-Path $loaderDir 'libopenxr_loader.so'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($aar)
try {
    $entry = $zip.Entries | Where-Object { $_.FullName -eq 'prefab/modules/openxr_loader/libs/android.arm64-v8a/libopenxr_loader.so' }
    if (-not $entry) { throw 'libopenxr_loader.so (arm64) not found in the AAR' }
    [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $loaderSo, $true)
} finally { $zip.Dispose() }

# --- Build ------------------------------------------------------------------------------------------
$build = Join-Path $repo 'upstream\opencomposite-build'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
& $cmake -S (Join-Path $repo 'android\native\opencomposite') -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$ndk\build\cmake\android.toolchain.cmake" '-DANDROID_ABI=arm64-v8a' `
    '-DANDROID_PLATFORM=android-32' '-DANDROID_STL=c++_static' '-DCMAKE_BUILD_TYPE=Release' `
    "-DOC_SRC=$src" "-DOPENXR_LOADER_SO=$loaderSo" "-DPython_EXECUTABLE=$($python.Source)"
if ($LASTEXITCODE -ne 0) { throw 'configure failed' }
& $cmake --build $build --target openvr_api -j 8
if ($LASTEXITCODE -ne 0) { throw 'build failed' }

$out = Join-Path $repo 'android\native-out\arm64-v8a'
New-Item -ItemType Directory -Force $out | Out-Null
$strip = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-strip.exe'
& $strip --strip-unneeded -o (Join-Path $out 'libopenvr_api.so') (Join-Path $build 'libopenvr_api.so')
if ($LASTEXITCODE -ne 0) { throw 'strip failed' }
Set-Content (Join-Path $out 'opencomposite.version') $Commit
Write-Host 'libopenvr_api.so ->' $out

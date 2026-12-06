<#
.SYNOPSIS
  Downloads the extra native toolchain CraftXR needs for the GL layer (Milestone 4) into
  android/.toolchain (git-ignored). Nothing is installed system-wide; delete the folder to remove it.

  - Android NDK r27d (LTS)  - Google, SHA-1 from dl.google.com/android/repository/repository2-3.xml
  - CMake 4.5.1             - Kitware, SHA-256 from cmake-4.5.1-SHA-256.txt
  - Ninja 1.13.2            - ninja-build, SHA-256 from the GitHub release

.EXAMPLE
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/fetch-toolchain.ps1
#>
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot '..\android\.toolchain'
$dl = Join-Path $root 'downloads'
New-Item -ItemType Directory -Force $dl | Out-Null

$items = @(
    @{ Name = 'ndk-r27d'; Url = 'https://dl.google.com/android/repository/android-ndk-r27d-windows.zip';
       Algo = 'SHA1'; Hash = '56607cbccd3642d4a1991f6bb3114a00f884f426'; Inner = 'android-ndk-r27d' },
    @{ Name = 'cmake-4.5.1'; Url = 'https://github.com/Kitware/CMake/releases/download/v4.5.1/cmake-4.5.1-windows-x86_64.zip';
       Algo = 'SHA256'; Hash = 'bfe6eadb245dc8213e0d3feea316b520cb2aae92f5667ffd76059ba6b05c430c'; Inner = 'cmake-4.5.1-windows-x86_64' },
    @{ Name = 'ninja-1.13.2'; Url = 'https://github.com/ninja-build/ninja/releases/download/v1.13.2/ninja-win.zip';
       Algo = 'SHA256'; Hash = '07fc8261b42b20e71d1720b39068c2e14ffcee6396b76fb7a795fb460b78dc65'; Inner = $null }
)

foreach ($it in $items) {
    $target = Join-Path $root $it.Name
    if (Test-Path (Join-Path $target '.craftxr-ok')) { Write-Host "$($it.Name): present"; continue }
    $zip = Join-Path $dl ([IO.Path]::GetFileName($it.Url))
    if (-not (Test-Path $zip) -or (Get-FileHash $zip -Algorithm $it.Algo).Hash -ne $it.Hash.ToUpper()) {
        Write-Host "$($it.Name): downloading $($it.Url)"
        & curl.exe -fL --retry 3 -C - -o $zip $it.Url
        if ($LASTEXITCODE -ne 0) { throw "download failed: $($it.Url)" }
    }
    $actual = (Get-FileHash $zip -Algorithm $it.Algo).Hash
    if ($actual -ne $it.Hash.ToUpper()) { Remove-Item $zip; throw "$($it.Name): $($it.Algo) mismatch ($actual)" }
    Write-Host "$($it.Name): verified, extracting"
    $tmp = "$target.tmp"
    if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
    New-Item -ItemType Directory -Force $tmp | Out-Null
    & (Join-Path $env:SystemRoot 'System32\tar.exe') -xf $zip -C $tmp  # bsdtar (reads zip); not Git's GNU tar
    if ($LASTEXITCODE -ne 0) { throw "extract failed: $zip" }
    if (Test-Path $target) { Remove-Item -Recurse -Force $target }
    if ($it.Inner) { Move-Item (Join-Path $tmp $it.Inner) $target; Remove-Item -Recurse -Force $tmp }
    else { Move-Item $tmp $target }
    Set-Content (Join-Path $target '.craftxr-ok') $it.Hash
    Remove-Item $zip
}
Write-Host 'Toolchain ready in' (Resolve-Path $root)

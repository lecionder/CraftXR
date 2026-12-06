<#
.SYNOPSIS
  DEVELOPER TEST ONLY. Copies Minecraft: Java Edition game files from YOUR OWN PC install (the official
  launcher's .minecraft) to the headset, then starts CraftXR's debug-only offline test. It is meant for
  testing before Microsoft sign-in works; normal installs download from Mojang for a signed-in owner.

  - Copies only what the version JSON lists: client jar, libraries, log config, asset index + objects.
    Never reads the launcher's account/credential files.
  - Files go to the app's own storage on the headset (Android/data/dev.craftxr/files/minecraft); they are
    never added to the repository or the APK. Do not share them.
  - The app verifies every file's SHA-1 and refuses to download Mojang files in this mode; it downloads only
    Fabric, Vivecraft (+ deps) and, if needed, the Java runtime. The offline session works only in debug builds
    and only for singleplayer.

  First, in the official Minecraft Launcher, create an installation of the version and press Play once (that
  downloads every file), then quit the game.

.EXAMPLE
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/dev-import-minecraft.ps1 -Version 1.21.1 -PlayerName Steve
#>
param(
    [string]$Version = '1.21.1',
    [Parameter(Mandatory = $true)][ValidatePattern('^[A-Za-z0-9_]{3,16}$')][string]$PlayerName,
    [string]$MinecraftDir = (Join-Path $env:APPDATA '.minecraft'),
    [switch]$NoLaunch
)
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path (Join-Path $PSScriptRoot '..')
$adb = 'C:\Program Files\Unity\Hub\Editor\2022.3.62f3\Editor\Data\PlaybackEngines\AndroidPlayer\SDK\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { throw "adb not found at $adb" }

$versionJsonPath = Join-Path $MinecraftDir "versions\$Version\$Version.json"
if (-not (Test-Path $versionJsonPath)) {
    throw "Minecraft $Version is not installed in $MinecraftDir. In the official launcher: Installations > New > $Version, press Play once, then quit."
}
$v = Get-Content -Raw $versionJsonPath | ConvertFrom-Json

# Relative paths (under .minecraft) of everything the version needs, with the expected SHA-1 where cheap to check.
$files = New-Object System.Collections.Generic.List[object]
function Add-File([string]$rel, [string]$sha1, [long]$size) { $files.Add([pscustomobject]@{ Rel = $rel; Sha1 = $sha1; Size = $size }) }

Add-File "versions/$Version/$Version.json" $null 0
Add-File "versions/$Version/$Version.jar" $v.downloads.client.sha1 $v.downloads.client.size
foreach ($lib in $v.libraries) {
    $a = $lib.downloads.artifact
    if (-not $a) { continue }
    if ($lib.name -match ':natives-') { continue }  # desktop natives: CraftXR ships its own Android builds
    # Mojang rules evaluated as "linux", like the app's LibraryRules (last matching rule wins).
    if ($lib.rules) {
        $allowed = $false
        foreach ($r in $lib.rules) {
            if (-not $r.os -or $r.os.name -eq 'linux') { $allowed = ($r.action -eq 'allow') }
        }
        if (-not $allowed) { continue }
    }
    # Open-source libraries missing on this PC (e.g. Linux-only netty epoll jars) are fetched by the app from
    # Maven Central; only Mojang's own libraries are required here.
    $mojang = $lib.name -match '^(com\.mojang|net\.minecraft)[.:]'
    if (-not $mojang -and -not (Test-Path (Join-Path $MinecraftDir "libraries/$($a.path)"))) { continue }
    Add-File "libraries/$($a.path)" $a.sha1 $a.size
}
if ($v.logging.client.file) { Add-File "assets/log_configs/$($v.logging.client.file.id)" $v.logging.client.file.sha1 $v.logging.client.file.size }
$indexRel = "assets/indexes/$($v.assetIndex.id).json"
Add-File $indexRel $v.assetIndex.sha1 $v.assetIndex.size
$indexPath = Join-Path $MinecraftDir $indexRel
if (-not (Test-Path $indexPath)) { throw "Asset index $indexRel missing: start $Version once in the official launcher." }
$index = Get-Content -Raw $indexPath | ConvertFrom-Json
$seen = @{}
foreach ($p in $index.objects.PSObject.Properties) {
    $h = $p.Value.hash
    if ($seen.ContainsKey($h)) { continue }
    $seen[$h] = $true
    Add-File "assets/objects/$($h.Substring(0,2))/$h" $null $p.Value.size  # size here; the headset checks SHA-1
}

# Check presence (+ SHA-1 for jars and metadata) on the PC first.
$missing = @()
foreach ($f in $files) {
    $src = Join-Path $MinecraftDir $f.Rel
    if (-not (Test-Path $src)) { $missing += $f.Rel; continue }
    if ($f.Size -gt 0 -and (Get-Item $src).Length -ne $f.Size) { $missing += $f.Rel; continue }
    if ($f.Sha1 -and (Get-FileHash -Algorithm SHA1 $src).Hash.ToLowerInvariant() -ne $f.Sha1) { $missing += $f.Rel }
}
if ($missing.Count -gt 0) {
    throw "$($missing.Count) of $($files.Count) files are missing or damaged in $MinecraftDir (first: $($missing[0])). Start $Version once in the official launcher, then retry."
}
$total = ($files | ForEach-Object { (Get-Item (Join-Path $MinecraftDir $_.Rel)).Length } | Measure-Object -Sum).Sum
Write-Host ("{0} files verified on the PC ({1:N0} MB)" -f $files.Count, ($total / 1MB))

# Stage with hard links (no extra disk space), then push the tree in one adb call.
$stage = Join-Path $repo "upstream\dev-import\$Version"
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
foreach ($f in $files) {
    $dst = Join-Path $stage $f.Rel
    New-Item -ItemType Directory -Force (Split-Path $dst) | Out-Null
    try { New-Item -ItemType HardLink -Path $dst -Target (Join-Path $MinecraftDir $f.Rel) | Out-Null }
    catch { Copy-Item (Join-Path $MinecraftDir $f.Rel) $dst }
}
$remote = '/sdcard/Android/data/dev.craftxr/files/minecraft'
# adb may not create folders in the app's storage (Android 11+): the debug app creates the tree, then we push.
& $adb shell rm -f "$remote/.dev-import-ready" | Out-Null
& $adb shell am start -n dev.craftxr/.launcher.LauncherActivity --ez dev_prepare_import true | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'adb: cannot start CraftXR (is the headset connected and the debug build installed?)' }
$ok = $false
for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 1
    & $adb shell test -f "$remote/.dev-import-ready"
    if ($LASTEXITCODE -eq 0) { $ok = $true; break }
}
if (-not $ok) { throw 'CraftXR did not prepare the import folders (select a 1.21.1 instance; see logcat CraftXR/Launcher)' }
foreach ($top in @('versions', 'libraries', 'assets')) {
    Write-Host "Pushing $top ..."
    & $adb push --sync (Join-Path $stage $top) "$remote/"
    if ($LASTEXITCODE -ne 0) { throw "adb push $top failed" }
}
Remove-Item -Recurse -Force $stage
Write-Host "Imported Minecraft $Version to the headset."

if (-not $NoLaunch) {
    # The selected instance must be a $Version instance. The debug app verifies every file, downloads Fabric +
    # Vivecraft, then starts the game with an offline session.
    & $adb shell am start -n dev.craftxr/.launcher.LauncherActivity --es dev_play_offline $PlayerName
}

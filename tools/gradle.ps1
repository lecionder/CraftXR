<#
.SYNOPSIS
  Runs CraftXR's Gradle build with the toolchain bundled in Unity 2022.3.62f3
  (OpenJDK 11, Android SDK 34, build-tools 34.0.0, NDK r23b, Gradle 7.5.1).

.EXAMPLE
  ./tools/gradle.ps1 assembleDebug
  ./tools/gradle.ps1 test
  ./tools/gradle.ps1 :app:installDebug

  Override paths with $env:CRAFTXR_UNITY (Unity editor folder) or set
  JAVA_HOME / ANDROID_HOME yourself to use a standalone toolchain.
#>
$ErrorActionPreference = 'Stop'

$unity = if ($env:CRAFTXR_UNITY) { $env:CRAFTXR_UNITY } else { 'C:\Program Files\Unity\Hub\Editor\2022.3.62f3' }
$androidPlayer = Join-Path $unity 'Editor\Data\PlaybackEngines\AndroidPlayer'
if (-not (Test-Path $androidPlayer)) { throw "Unity Android module not found at $androidPlayer" }

if (-not $env:JAVA_HOME) { $env:JAVA_HOME = Join-Path $androidPlayer 'OpenJDK' }
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $androidPlayer 'SDK' }
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$projectDir = Join-Path $PSScriptRoot '..\android' | Resolve-Path
$localProps = Join-Path $projectDir 'local.properties'
if (-not $env:ANDROID_NDK_HOME) { $env:ANDROID_NDK_HOME = Join-Path $androidPlayer 'NDK' }  # r23b
# ndk-build.cmd cannot cope with spaces ("Program Files") and AGP expands 8.3 short names, so
# point Gradle at a project-local directory junction instead (android/.toolchain is git-ignored).
if ($env:ANDROID_NDK_HOME -match ' ' -and (Test-Path $env:ANDROID_NDK_HOME)) {
    $junction = Join-Path $PSScriptRoot '..\android\.toolchain\ndk-r23b'
    if (-not (Test-Path $junction)) {
        New-Item -ItemType Directory -Force (Split-Path $junction) | Out-Null
        New-Item -ItemType Junction -Path $junction -Target $env:ANDROID_NDK_HOME | Out-Null
    }
    $env:ANDROID_NDK_HOME = (Resolve-Path $junction).Path
}
function Format-PropPath([string]$p) { $p -replace '\\', '\\' -replace ':', '\:' }
$props = @(('sdk.dir=' + (Format-PropPath $env:ANDROID_HOME)), ('ndk.dir=' + (Format-PropPath $env:ANDROID_NDK_HOME)))
Set-Content -Path $localProps -Value $props -Encoding ascii

$gradleHome = Join-Path $androidPlayer 'Tools\gradle'
$launcher = Get-ChildItem (Join-Path $gradleHome 'lib') -Filter 'gradle-launcher-*.jar' | Select-Object -First 1
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'

& $java "-Dorg.gradle.appname=gradle" -cp $launcher.FullName org.gradle.launcher.GradleMain -p $projectDir @args
exit $LASTEXITCODE

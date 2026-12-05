<#
.SYNOPSIS
  Runs CraftXR's Gradle build with the toolchain bundled in Unity 2022.3.62f3
  (OpenJDK 11, Android SDK 34, build-tools 34.0.0, Gradle 7.5.1).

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
$sdkLine = 'sdk.dir=' + ($env:ANDROID_HOME -replace '\\', '\\' -replace ':', '\:')
Set-Content -Path $localProps -Value $sdkLine -Encoding ascii

$gradleHome = Join-Path $androidPlayer 'Tools\gradle'
$launcher = Get-ChildItem (Join-Path $gradleHome 'lib') -Filter 'gradle-launcher-*.jar' | Select-Object -First 1
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'

& $java "-Dorg.gradle.appname=gradle" -cp $launcher.FullName org.gradle.launcher.GradleMain -p $projectDir @args
exit $LASTEXITCODE

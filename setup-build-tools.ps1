# Downloads what build.ps1 needs into tools\ (Windows x64). Nothing is installed system-wide.
#
#   .\setup-build-tools.ps1            JDK 17 (Eclipse Temurin) + Android build-tools 34, platform 34, platform-tools  (~350 MB)
#   .\setup-build-tools.ps1 -AdbOnly   only Android platform-tools (adb), enough for install.ps1  (~7 MB)
#
# Sources: api.adoptium.net (JDK) and dl.google.com/android/repository (Android SDK, Android SDK license applies).
param([switch]$AdbOnly)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'   # makes Invoke-WebRequest much faster

$tools = Join-Path $PSScriptRoot 'tools'
$sdk = Join-Path $tools 'sdk'
$tmp = Join-Path $tools '_download'
New-Item -ItemType Directory -Force $sdk, $tmp | Out-Null

# Downloads a zip and puts its single top-level folder (or its contents) at $dest.
function Get-ZipTo($url, $dest) {
    if (Test-Path $dest) { Write-Host "ok   $dest (already there)"; return }
    $zip = Join-Path $tmp 'pkg.zip'; $x = Join-Path $tmp 'x'
    Write-Host "get  $url"
    Invoke-WebRequest -UseBasicParsing $url -OutFile $zip
    if (Test-Path $x) { Remove-Item -Recurse -Force $x }
    Expand-Archive $zip $x
    $top = @(Get-ChildItem $x)
    $src = if ($top.Count -eq 1 -and $top[0].PSIsContainer) { $top[0].FullName } else { $x }
    New-Item -ItemType Directory -Force (Split-Path $dest) | Out-Null
    Move-Item $src $dest
    Remove-Item -Recurse -Force $zip, $x -ErrorAction SilentlyContinue
    Write-Host "ok   $dest"
}

$repo = 'https://dl.google.com/android/repository/'
Get-ZipTo "${repo}platform-tools-latest-windows.zip" (Join-Path $sdk 'platform-tools')

if (-not $AdbOnly) {
    Get-ZipTo "${repo}build-tools_r34-windows.zip" (Join-Path $sdk 'build-tools\34.0.0')
    Get-ZipTo "${repo}platform-34-ext7_r03.zip" (Join-Path $sdk 'platforms\android-34')
    if (-not (Get-ChildItem $tools -Directory -Filter 'jdk*' -ErrorAction SilentlyContinue)) {
        Get-ZipTo 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse' (Join-Path $tools 'jdk-17')
    } else { Write-Host 'ok   JDK (already there)' }
}
Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
Write-Host 'Done.' -ForegroundColor Green

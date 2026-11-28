# Installs Dabba Launcher on an Android TV over Wi-Fi and sets it up (Home app, permissions, remote control).
#
# Usage:   .\install.ps1 -Ip 192.168.1.50
#          .\install.ps1 -Ip 192.168.1.50 -Port 5555 -Apk path\to\DabbaLauncher.apk
#
# Needs: the TV's "Network debugging" / "ADB debugging" switched on (see README), and adb
# (tools\sdk\platform-tools from setup-build-tools.ps1 -AdbOnly, or any adb on your PATH).
param(
    [Parameter(Mandatory = $true)][string]$Ip,
    [int]$Port = 5555,
    [string]$Apk
)

$pkg = 'com.dabba.launcher'
$svc = "$pkg/$pkg.RemoteAccessibilityService"

# --- find adb
$adb = Join-Path $PSScriptRoot 'tools\sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { $adb = $cmd.Source }
    else { Write-Host 'adb not found. Run  .\setup-build-tools.ps1 -AdbOnly  first (or install Android platform-tools).' -ForegroundColor Red; exit 1 }
}

# --- pick the APK: an explicit -Apk, else your own build, else the prebuilt one in release\
if (-not $Apk) {
    $built = Join-Path $PSScriptRoot 'DabbaLauncher.apk'
    $Apk = if (Test-Path $built) { $built } else { Join-Path $PSScriptRoot 'release\DabbaLauncher.apk' }
}
if (-not (Test-Path $Apk)) { Write-Host "APK not found: $Apk" -ForegroundColor Red; exit 1 }

$target = "${Ip}:$Port"
function Invoke-Tv { & $adb -s $target shell @args }

Write-Host "Connecting to $target ..."
& $adb connect $target | Write-Host
$state = (& $adb -s $target get-state 2>&1) -join ' '
if ($state -match 'unauthorized') {
    Write-Host 'The TV is asking "Allow debugging?" - pick Always allow on the TV, then run this again.' -ForegroundColor Yellow; exit 1
}
if ($state -notmatch 'device') {
    Write-Host "Could not reach the TV ($state). Check the IP, that both are on the same Wi-Fi, and that network debugging is on." -ForegroundColor Red; exit 1
}

Write-Host "Installing $Apk ..."
& $adb -s $target install -r $Apk
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Install failed. If it says INSTALL_FAILED_UPDATE_INCOMPATIBLE, a copy signed with another key is installed:' -ForegroundColor Red
    Write-Host "  & '$adb' -s $target uninstall $pkg   (then run this again)" -ForegroundColor Red
    exit 1
}

# --- permissions the launcher can't ask for on a TV
Invoke-Tv pm grant $pkg android.permission.WRITE_SECURE_SETTINGS   # re-enables its remote-control service after reboots
Invoke-Tv pm grant $pkg android.permission.RECORD_AUDIO            # music visualiser in party mode (reads the TV's audio output only)
Invoke-Tv appops set $pkg WRITE_SETTINGS allow                     # Sleep button (screen brightness)

# --- turn on the remote-control accessibility service, keeping any the TV already uses
$cur = ((Invoke-Tv settings get secure enabled_accessibility_services) -join '').Trim()
if ($cur -eq 'null') { $cur = '' }
if ($cur -notlike "*$svc*") {
    $next = if ($cur) { "${cur}:$svc" } else { $svc }
    Invoke-Tv settings put secure enabled_accessibility_services "'$next'"
}
Invoke-Tv settings put secure accessibility_enabled 1

# --- make it the Home app (Android 7+; on other TVs press Home and pick Dabba Launcher)
Invoke-Tv cmd package set-home-activity "$pkg/.MainActivity"
Invoke-Tv am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$pkg/.MainActivity" | Out-Null

Write-Host ''
Write-Host 'Done. Dabba Launcher is your TV home screen.' -ForegroundColor Green
Write-Host "Phone/laptop remote:  http://${Ip}:8765   (same Wi-Fi; the PIN is shown on the TV home screen)" -ForegroundColor Green

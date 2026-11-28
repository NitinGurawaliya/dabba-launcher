# OPTIONAL. Switches off (pm disable-user) every package listed in a list file. Reversible: see restore.ps1.
# packages.txt was made for one VSTV / MediaTek TV - review it (or write your own list) before running.
#
#   .\debloat\apply.ps1 -Tv 192.168.1.50:5555
#   .\debloat\apply.ps1 -Tv 192.168.1.50:5555 -List .\debloat\my-tv.txt
param(
    [Parameter(Mandatory = $true)][string]$Tv,
    [string]$List = (Join-Path $PSScriptRoot 'packages.txt')
)
$adb = Join-Path $PSScriptRoot '..\tools\sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { $adb = 'adb' }
& $adb connect $Tv | Out-Null
$log = Join-Path $PSScriptRoot 'applied.log'
$installed = (& $adb -s $Tv shell pm list packages) -replace '^package:', ''
$pkgs = Get-Content $List | ForEach-Object { ($_ -replace '#.*$', '').Trim() } | Where-Object { $_ }
foreach ($p in $pkgs) {
    if ($installed -notcontains $p) { Write-Host "skip $p (not on this TV)"; continue }
    $r = (& $adb -s $Tv shell pm disable-user --user 0 $p 2>&1) -join ' '
    $line = "{0}  {1}  {2}" -f (Get-Date -Format s), $p, $r
    Add-Content $log $line
    Write-Host $line
}

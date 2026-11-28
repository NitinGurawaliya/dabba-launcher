# Switches back on every package in the list (undoes apply.ps1).
#
#   .\debloat\restore.ps1 -Tv 192.168.1.50:5555
param(
    [Parameter(Mandatory = $true)][string]$Tv,
    [string]$List = (Join-Path $PSScriptRoot 'packages.txt')
)
$adb = Join-Path $PSScriptRoot '..\tools\sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { $adb = 'adb' }
& $adb connect $Tv | Out-Null
$pkgs = Get-Content $List | ForEach-Object { ($_ -replace '#.*$', '').Trim() } | Where-Object { $_ }
foreach ($p in $pkgs) {
    $r = (& $adb -s $Tv shell pm enable $p 2>&1) -join ' '
    Write-Host "$p  $r"
}

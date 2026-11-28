# Dance renderer for party mode. Usage (from the project folder):
#   1) python -I -m http.server 8124 --bind 127.0.0.1 --directory tools\dance-render
#   2) powershell -File tools\dance-render\cast.ps1 -Char pip -Move disco -Query "move=disco"
# Writes assets\dancers\<Char>\<Move>.bin.gz (DNC2) and a preview PNG in tools\dance-render\out.
# dl\ holds three.js r160 (MIT) and the two example models from the three.js repo: get them with fetch-libs.ps1.
# ext\ holds extra rig modules (build(THREE) -> { root, torso, head, armL, armR, hipL, hipR, armRest }); use -Char <module name>.
param([string]$Char, [string]$Move, [string]$Query, [int]$Frames = 32, [int]$W = 176, [int]$H = 256, [double]$Fit = 1)
# Renders one move of one character via headless Edge and writes
#   assets\dancers\<Char>\<Move>.bin.gz  (magic "DNC2", w, h, frames, cycleMs, flags, bpm, then frames)
# plus a 6-frame preview PNG in the scratchpad.
$scratch = Join-Path $PSScriptRoot 'out'; New-Item -ItemType Directory -Force $scratch | Out-Null
$edge = "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe"
$url = "http://127.0.0.1:8124/page/cast.html?m=$Char&n=$Frames&w=$W&h=$H&fit=$Fit&$Query"
$dom = & $edge --headless=new --use-angle=swiftshader --enable-unsafe-swiftshader --no-first-run `
    "--user-data-dir=$scratch\edgeprof" --virtual-time-budget=180000 --dump-dom $url 2>$null | Out-String
$m = [regex]::Match($dom, '<pre id="out">(.*?)</pre>', 'Singleline')
$txt = [System.Net.WebUtility]::HtmlDecode($m.Groups[1].Value)
if (-not $txt.StartsWith('{')) { "FAILED $Char/$Move : " + $txt.Substring(0, [Math]::Min(500, $txt.Length)); exit 1 }
$j = $txt | ConvertFrom-Json
$bytes = [Convert]::FromBase64String($j.data)
$dir = "$(Join-Path $PSScriptRoot '..\..\assets\dancers')\$Char"
New-Item -ItemType Directory -Force $dir | Out-Null
$ms = New-Object IO.MemoryStream; $bw = New-Object IO.BinaryWriter($ms)
$bw.Write([byte[]][char[]]'DNC2')
$bw.Write([int]$j.w); $bw.Write([int]$j.h); $bw.Write([int]$j.frames); $bw.Write([int]([double]$j.seconds * 1000))
$bw.Write([int]$j.seamless); $bw.Write([int]$j.bpm); $bw.Write($bytes); $bw.Flush()
$gzPath = "$dir\$Move.bin.gz"
$fs = [IO.File]::Create($gzPath); $gz = New-Object IO.Compression.GZipStream($fs, [IO.Compression.CompressionLevel]::Optimal)
$ms.Position = 0; $ms.CopyTo($gz); $gz.Close(); $fs.Close()
"{0}/{1}: {2} frames, {3:N2}s, {4:N0} KB" -f $Char, $Move, $j.frames, [double]$j.seconds, ((Get-Item $gzPath).Length / 1KB)
Add-Type -AssemblyName System.Drawing
$n = 6; $sheet = New-Object Drawing.Bitmap ($j.w * $n), $j.h
for ($k = 0; $k -lt $n; $k++) {
  $off = [int]([Math]::Floor($k * $j.frames / $n)) * $j.w * $j.h
  for ($y = 0; $y -lt $j.h; $y++) { for ($x = 0; $x -lt $j.w; $x++) {
    $v = $bytes[$off + $y * $j.w + $x] / 255.0
    $sheet.SetPixel($k * $j.w + $x, $y, [Drawing.Color]::FromArgb(255, [int](10 + 100 * $v), [int](10 + 220 * $v), [int](20 + 235 * $v)))
  } }
}
$sheet.Save("$scratch\prev-$Char-$Move.png"); $sheet.Dispose()


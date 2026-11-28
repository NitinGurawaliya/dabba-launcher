# Builds DabbaLauncher.apk without Gradle (aapt2 + javac + d8 + apksigner).
# Expects tools\jdk-* and tools\sdk\{build-tools,platforms} next to this script.

$root = $PSScriptRoot
$sdk  = Join-Path $root 'tools\sdk'
$bt   = (Get-ChildItem "$sdk\build-tools" -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
$plat = (Get-ChildItem "$sdk\platforms"   -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
$jar  = Join-Path $plat 'android.jar'
$jdk  = (Get-ChildItem "$root\tools" -Directory -Filter 'jdk*' | Select-Object -First 1).FullName
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$env:Path"

function Test-Step($name) { if ($LASTEXITCODE -ne 0) { Write-Host "FAILED: $name" -ForegroundColor Red; exit 1 } }

$out = Join-Path $root 'build'
if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force "$out\classes", "$out\dex" | Out-Null

& "$bt\aapt2.exe" compile --dir "$root\res" -o "$out\res.zip";                         Test-Step 'aapt2 compile'
& "$bt\aapt2.exe" link -o "$out\unsigned.apk" -I $jar --manifest "$root\AndroidManifest.xml" `
    --min-sdk-version 21 --target-sdk-version 34 --version-code 31 --version-name 4.4 "$out\res.zip"; Test-Step 'aapt2 link'

$src = Get-ChildItem "$root\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& javac --release 11 -encoding UTF-8 -nowarn -classpath $jar -d "$out\classes" $src;    Test-Step 'javac'
& jar cf "$out\classes.jar" -C "$out\classes" .;                                         Test-Step 'jar'
& "$bt\d8.bat" --release --min-api 21 --lib $jar --output "$out\dex" "$out\classes.jar"; Test-Step 'd8'

Push-Location "$out\dex"
& jar uf "$out\unsigned.apk" classes.dex;                                                Test-Step 'add dex'
Pop-Location
# Assets are added with jar (not aapt2 -A), which keeps forward slashes in paths on Windows.
& jar uf "$out\unsigned.apk" -C $root assets;                                            Test-Step 'add assets'

& "$bt\zipalign.exe" -f -p 4 "$out\unsigned.apk" "$out\aligned.apk";                    Test-Step 'zipalign'

$ks = Join-Path $root 'tools\debug.keystore'
if (-not (Test-Path $ks)) {
    & keytool -genkeypair -keystore $ks -storepass android -keypass android -alias debug `
        -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Dabba Launcher';            Test-Step 'keytool'
}
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android `
    --ks-key-alias debug --out "$root\DabbaLauncher.apk" "$out\aligned.apk";             Test-Step 'apksigner'

Write-Host "Built $root\DabbaLauncher.apk" -ForegroundColor Green


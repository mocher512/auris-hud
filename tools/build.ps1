# Builds and signs AurisHUD.apk without Gradle (aapt + ecj + d8 + zipalign + apksigner).
# Usage: $env:AURISHUD_KS_PASS='...'; pwsh tools/build.ps1   (keystore aurishud.jks stays local, not in git)
$ErrorActionPreference = 'Stop'
$root   = Split-Path -Parent $PSScriptRoot
$sdk    = 'C:\Program Files (x86)\Android\android-sdk'
$bt     = Join-Path $sdk 'build-tools\32.0.0'
$jar    = Join-Path $sdk 'platforms\android-33\android.jar'
$java   = 'C:\Program Files\Java\jre1.8.0_481\bin\java.exe'
$ecj    = if ($env:ECJ_JAR) { $env:ECJ_JAR } else { (Get-ChildItem -Path "$env:USERPROFILE\.t3" -Recurse -Filter 'ecj*.jar' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName }
$ksPass = $env:AURISHUD_KS_PASS
if (-not $ksPass) { throw 'Set $env:AURISHUD_KS_PASS (keystore password)' }
if (-not $ecj) { throw 'ecj.jar not found (set ECJ_JAR)' }

$b = Join-Path $root 'build'
Remove-Item -Recurse -Force (Join-Path $b 'gen'),(Join-Path $b 'obj'),(Join-Path $b 'dex') -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force (Join-Path $b 'gen'),(Join-Path $b 'obj'),(Join-Path $b 'dex') | Out-Null
$unsigned = Join-Path $b 'unsigned.apk'; $aligned = Join-Path $b 'aligned.apk'
Remove-Item -Force $unsigned,$aligned -ErrorAction SilentlyContinue

& "$bt\aapt.exe" package -f -m -J "$b\gen" -M "$root\AndroidManifest.xml" -S "$root\res" -I $jar -F $unsigned
if ($LASTEXITCODE) { throw 'aapt failed' }

$srcs = Get-ChildItem -Recurse "$root\src","$b\gen" -Filter *.java | ForEach-Object { $_.FullName }
& $java -jar $ecj -encoding UTF-8 -source 1.8 -target 1.8 -nowarn -cp $jar -d "$b\obj" @srcs
if ($LASTEXITCODE) { throw 'ecj compile failed' }

$classesJar = Join-Path $b 'classes.jar'
Remove-Item -Force $classesJar -ErrorAction SilentlyContinue
Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::CreateFromDirectory("$b\obj", $classesJar)
& "$bt\d8.bat" --release --min-api 26 --lib $jar --output "$b\dex" $classesJar
if ($LASTEXITCODE) { throw 'd8 failed' }

Push-Location "$b\dex"
& "$bt\aapt.exe" add $unsigned classes.dex | Out-Null
Pop-Location
& "$bt\zipalign.exe" -f -p 4 $unsigned $aligned
if ($LASTEXITCODE) { throw 'zipalign failed' }

$out = Join-Path $root 'AurisHUD.apk'
& "$bt\apksigner.bat" sign --ks "$root\aurishud.jks" --ks-pass "pass:$ksPass" --out $out $aligned
if ($LASTEXITCODE) { throw 'apksigner failed' }
& "$bt\apksigner.bat" verify $out
if ($LASTEXITCODE) { throw 'verify failed' }
Write-Host "OK -> $out ($((Get-Item $out).Length) bytes)"

$ErrorActionPreference = "Stop"

Set-Location "<LOCAL_WORKSPACE>/ble-hid-typer"

$appDir = "android-app"
$sdkDir = ".android-sdk"
$btDir = "$sdkDir\build-tools\35.0.0"
$androidJar = "$sdkDir\platforms\android-34\android.jar"

if (-not (Test-Path $androidJar)) { throw "Missing $androidJar" }

$buildDir = "$appDir\build"
$genDir = "$buildDir\gen"
$objDir = "$buildDir\obj"
$dexDir = "$buildDir\dex"
$resZip = "$buildDir\res.zip"

Remove-Item -Recurse -Force $buildDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $genDir, $objDir, $dexDir | Out-Null

Write-Host "[1/6] Compiling resources with aapt2..."
& "$btDir\aapt2.exe" compile --dir "$appDir\res" -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] Linking resources + offline assets (KB & 19,900 drugs)..."
& "$btDir\aapt2.exe" link `
    -o "$buildDir\unsigned.apk" `
    -I $androidJar `
    --manifest "$appDir\AndroidManifest.xml" `
    -A "$appDir\assets" `
    --java $genDir `
    --auto-add-overlay `
    $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources (target JDK 11)..."
$javaFiles = @(
    "$genDir\com\bletyper\app\R.java"
) + (Get-ChildItem -Path "$appDir\src" -Recurse -Filter "*.java" | ForEach-Object { Resolve-Path -Relative $_.FullName })
& javac --release 11 -encoding UTF-8 -classpath $androidJar -d $objDir @javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Converting .class to classes.dex with d8..."
$classFiles = Get-ChildItem -Path $objDir -Recurse -Filter "*.class" | ForEach-Object { Resolve-Path -Relative $_.FullName }
& "$btDir\d8.bat" --lib $androidJar --output $dexDir --min-api 26 @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex and aligning APK..."
Add-Type -AssemblyName System.IO.Compression.FileSystem
$unsignedFull = (Resolve-Path "$buildDir\unsigned.apk").Path
$dexFull = (Resolve-Path "$dexDir\classes.dex").Path
$zip = [System.IO.Compression.ZipFile]::Open($unsignedFull, "Update")
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dexFull, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

& "$btDir\zipalign.exe" -f 4 "$buildDir\unsigned.apk" "$buildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK..."
$ks = "$appDir\debug.keystore"
if (-not (Test-Path $ks)) {
    $javaHome = (java -XshowSettings:properties -version 2>&1 | Select-String "java.home = (.+)").Matches[0].Groups[1].Value.Trim()
    $keytool = Join-Path $javaHome "bin\keytool.exe"
    & $keytool -genkeypair -v -keystore $ks -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=BLE Typer, OU=Dev, O=BLETyper, L=City, S=State, C=CN"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
$outApk = "BLE-Typer-S3.apk"
& "$btDir\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $outApk "$buildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
& "$btDir\apksigner.bat" verify $outApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host "SUCCESS: Built $outApk"
Get-Item $outApk | Select-Object FullName, Length

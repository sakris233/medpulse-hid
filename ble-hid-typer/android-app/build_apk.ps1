$ErrorActionPreference = "Stop"

Set-Location (Split-Path -Parent $PSScriptRoot)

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

Write-Host "[2/6] Linking resources (assets packaged with POSIX '/' in Step 5)..."
& "$btDir\aapt2.exe" link `
    -o "$buildDir\unsigned.apk" `
    -I $androidJar `
    --manifest "$appDir\AndroidManifest.xml" `
    --java $genDir `
    --auto-add-overlay `
    $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources (target JDK 11)..."
$javaFiles = @(
    "$genDir\com\bletyper\app\R.java"
) + (Get-ChildItem -Path "$appDir\src" -Recurse -Filter "*.java" | Sort-Object FullName | ForEach-Object { Resolve-Path -Relative $_.FullName })
$sourcesFile = "$buildDir\sources.txt"
$normalizedSources = $javaFiles | ForEach-Object { ($_ -replace '\\', '/') }
[System.IO.File]::WriteAllLines((Join-Path (Get-Location).Path $sourcesFile), $normalizedSources, (New-Object System.Text.UTF8Encoding($false)))
& javac --release 11 -encoding UTF-8 -classpath $androidJar -d $objDir "@$sourcesFile"
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Converting .class to classes.dex with d8..."
$javaHome = $env:JAVA_HOME
if (-not $javaHome -or -not (Test-Path (Join-Path $javaHome "bin\jar.exe"))) {
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $propsOut = & java -XshowSettings:properties -version 2>&1
    $ErrorActionPreference = $prevEap
    $javaHome = ($propsOut | Select-String "java\.home = (.+)").Matches[0].Groups[1].Value.Trim()
}
$jarTool = Join-Path $javaHome "bin\jar.exe"
$classesJar = "$buildDir\classes.jar"
& $jarTool cfM $classesJar -C $objDir .
if ($LASTEXITCODE -ne 0) { throw "jar packaging failed" }
& "$btDir\d8.bat" --lib $androidJar --output $dexDir --min-api 26 $classesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex + offline assets (POSIX '/') and aligning APK..."
Add-Type -AssemblyName System.IO.Compression.FileSystem
$unsignedFull = (Resolve-Path "$buildDir\unsigned.apk").Path
$dexFull = (Resolve-Path "$dexDir\classes.dex").Path
$assetsDir = "$appDir\assets"
if (-not (Test-Path $assetsDir)) { throw "Missing assets directory: $assetsDir" }
$assetsRoot = (Resolve-Path $assetsDir).Path.TrimEnd('\', '/')
$noCompressExts = @(".gz", ".png", ".jpg", ".jpeg", ".webp", ".zip", ".mp3", ".ogg", ".m4a")

$zip = [System.IO.Compression.ZipFile]::Open($unsignedFull, "Update")
try {
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $zip, $dexFull, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null

    $assetFiles = Get-ChildItem -Path $assetsRoot -Recurse -File | Sort-Object FullName
    foreach ($file in $assetFiles) {
        $relPath = $file.FullName.Substring($assetsRoot.Length).TrimStart('\', '/').Replace('\', '/')
        $entryName = "assets/$relPath"
        if ($entryName.Contains('\')) {
            throw "Invalid ZIP entry name containing backslash: $entryName"
        }
        $ext = $file.Extension.ToLowerInvariant()
        $level = if ($noCompressExts -contains $ext) {
            [System.IO.Compression.CompressionLevel]::NoCompression
        } else {
            [System.IO.Compression.CompressionLevel]::Optimal
        }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $zip, $file.FullName, $entryName, $level) | Out-Null
    }
} finally {
    $zip.Dispose()
}

& "$btDir\zipalign.exe" -f 4 "$buildDir\unsigned.apk" "$buildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK..."
$ks = "$appDir\debug.keystore"
if (-not (Test-Path $ks)) {
    $keytool = Join-Path $javaHome "bin\keytool.exe"
    & $keytool -genkeypair -v -keystore $ks -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=MedPulse-HID, OU=Dev, O=MedPulse-HID, L=City, S=State, C=CN"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
$outApk = "MedPulse-HID.apk"
& "$btDir\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $outApk "$buildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
& "$btDir\apksigner.bat" verify $outApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

# Sanity-check packaged APK assets: strictly POSIX '/' paths & required offline datasets present
$verifyZip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $outApk).Path)
try {
    $entrySet = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($e in $verifyZip.Entries) {
        if ($e.FullName.Contains('\')) {
            throw "APK contains non-POSIX backslash ZIP entry: $($e.FullName)"
        }
        $entrySet.Add($e.FullName) | Out-Null
    }
    $requiredAssets = @(
        "assets/kb/fanwen.json",
        "assets/kb/disease_kb.json",
        "assets/drugdb/drug-index.json"
    )
    for ($i = 0; $i -lt 20; $i++) {
        $requiredAssets += ("assets/drugdb/drug-detail-{0:D2}.json.gz" -f $i)
    }
    foreach ($req in $requiredAssets) {
        if (-not $entrySet.Contains($req)) {
            throw "APK missing required offline asset: $req"
        }
    }
} finally {
    $verifyZip.Dispose()
}

Write-Host "SUCCESS: Built $outApk"
Get-Item $outApk | Select-Object FullName, Length

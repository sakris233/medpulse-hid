$ErrorActionPreference = "Stop"

$sw = [System.Diagnostics.Stopwatch]::StartNew()
Set-Location (Split-Path -Parent $PSScriptRoot)

$appDir = "android-app"
$outDir = "$appDir\build\tests"
$testsDir = "$appDir\tests"

# Pure Java directories with zero android.* dependencies (easy to extend in future waves)
$pureJavaDirs = @(
    "$appDir\src\com\bletyper\app\model",
    "$appDir\src\com\bletyper\app\ai",
    "$appDir\src\com\bletyper\app\store"
)

# Individual pure Java files inside mixed packages (strictly zero android.* imports)
$pureJavaFiles = @(
    "$appDir\src\com\bletyper\app\media\WavSplitter.java",
    "$appDir\src\com\bletyper\app\ble\BleDeviceMatcher.java",
    "$appDir\src\com\bletyper\app\ble\WorkSessionState.java",
    "$appDir\src\com\bletyper\app\AiMedicalClient.java"
)

if (Test-Path $outDir) {
    Remove-Item -Recurse -Force $outDir
}
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$javaFiles = @()
foreach ($dir in $pureJavaDirs) {
    if (Test-Path $dir) {
        $javaFiles += Get-ChildItem -Path $dir -Recurse -Filter "*.java" | Sort-Object FullName | ForEach-Object { Resolve-Path -Relative $_.FullName }
    }
}
foreach ($file in $pureJavaFiles) {
    if (Test-Path $file) {
        $javaFiles += Resolve-Path -Relative $file
    }
}
if (-not (Test-Path $testsDir)) {
    Write-Error "Missing tests directory: $testsDir"
    exit 1
}
$wave5Test = "$testsDir\Wave5Tests.java"
if (-not (Test-Path $wave5Test)) {
    Write-Error "Missing Wave5 test suite: $wave5Test"
    exit 1
}
$wave6Test = "$testsDir\Wave6Tests.java"
if (-not (Test-Path $wave6Test)) {
    Write-Error "Missing Wave6 test suite: $wave6Test"
    exit 1
}
$wave7Test = "$testsDir\Wave7Tests.java"
if (-not (Test-Path $wave7Test)) {
    Write-Error "Missing Wave7 test suite: $wave7Test"
    exit 1
}
$javaFiles += Get-ChildItem -Path $testsDir -Recurse -Filter "*.java" | Sort-Object FullName | ForEach-Object { Resolve-Path -Relative $_.FullName }

if ($javaFiles.Count -eq 0) {
    Write-Error "No Java files found for pure Java unit tests."
    exit 1
}

$sourcesFile = "$outDir\sources.txt"
$normalizedSources = $javaFiles | ForEach-Object { ($_ -replace '\\', '/') }
[System.IO.File]::WriteAllLines((Join-Path (Get-Location).Path $sourcesFile), $normalizedSources, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[1/2] Compiling $($javaFiles.Count) pure Java source/test files (zero Android SDK)..."
& javac --release 11 -encoding UTF-8 -d $outDir "@$sourcesFile"
if ($LASTEXITCODE -ne 0) {
    Write-Host "FAIL: javac compilation failed with exit code $LASTEXITCODE"
    exit $LASTEXITCODE
}

Write-Host "[2/2] Running pure Java unit tests (Wave 0 + Wave 1A + Wave 1B + Wave 4 + Wave 5 + Wave 6 + Wave 7 via AllTests)..."
& java "-Dfile.encoding=UTF-8" -cp $outDir com.bletyper.app.tests.AllTests
$testExitCode = $LASTEXITCODE
$sw.Stop()

if ($testExitCode -ne 0) {
    Write-Host ("FAIL: Unit tests failed with exit code {0} ({1:N2}s)" -f $testExitCode, $sw.Elapsed.TotalSeconds)
    exit $testExitCode
}

Write-Host ("SUCCESS: Pure Java unit tests passed ({0:N2}s)" -f $sw.Elapsed.TotalSeconds)
exit 0

$ErrorActionPreference = "Stop"

$sw = [System.Diagnostics.Stopwatch]::StartNew()
Set-Location (Split-Path -Parent $PSScriptRoot)

$appDir = "android-app"
$outDir = "$appDir\build\tests"
$testsDir = "$appDir\tests"

# Pure Java directories with zero android.* dependencies (easy to extend in future waves)
$pureJavaDirs = @(
    "$appDir\src\com\bletyper\app\model",
    "$appDir\src\com\bletyper\app\store"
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
if (-not (Test-Path $testsDir)) {
    Write-Error "Missing tests directory: $testsDir"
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

Write-Host "[1/3] Compiling $($javaFiles.Count) pure Java source/test files (zero Android SDK)..."
& javac --release 11 -encoding UTF-8 -d $outDir "@$sourcesFile"
if ($LASTEXITCODE -ne 0) {
    Write-Host "FAIL: javac compilation failed with exit code $LASTEXITCODE"
    exit $LASTEXITCODE
}

Write-Host "[2/3] Running Wave 0 regression tests (AllTests)..."
& java "-Dfile.encoding=UTF-8" -cp $outDir com.bletyper.app.tests.AllTests
$allTestsExitCode = $LASTEXITCODE

if ($allTestsExitCode -ne 0) {
    $sw.Stop()
    Write-Host ("FAIL: AllTests failed with exit code {0} ({1:N2}s)" -f $allTestsExitCode, $sw.Elapsed.TotalSeconds)
    exit $allTestsExitCode
}

Write-Host "[3/3] Running Wave 1B storage/template/yellow tests (Wave1BTests)..."
& java "-Dfile.encoding=UTF-8" -cp $outDir com.bletyper.app.tests.Wave1BTests
$wave1BExitCode = $LASTEXITCODE
$sw.Stop()

if ($wave1BExitCode -ne 0) {
    Write-Host ("FAIL: Wave1BTests failed with exit code {0} ({1:N2}s)" -f $wave1BExitCode, $sw.Elapsed.TotalSeconds)
    exit $wave1BExitCode
}

Write-Host ("SUCCESS: AllTests and Wave1BTests passed ({0:N2}s)" -f $sw.Elapsed.TotalSeconds)
exit 0

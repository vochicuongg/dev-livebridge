# Installs the Samsung Health Data SDK AAR into
# android/app/libs from the zip downloaded from the
# Samsung Developer portal (Samsung account sign-in;
# the AAR is proprietary, not on Maven, and its licence
# bars redistribution, so it is never committed).
#
# One command, after downloading the SDK zip:
#   powershell -ExecutionPolicy Bypass -File D:\livebridge\tools\install-samsung-health-sdk.ps1
#
# Optional: pass the zip (or AAR) path explicitly:
#   ...install-samsung-health-sdk.ps1 -SdkPath C:\path\to\sdk.zip
param(
    [string]$SdkPath = ""
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$libsDir = Join-Path $repoRoot "android\app\libs"
New-Item -ItemType Directory -Force -Path $libsDir | Out-Null

function Find-SdkFile {
    if ($SdkPath -ne "") {
        if (-not (Test-Path $SdkPath)) {
            throw "Not found: $SdkPath"
        }
        return (Get-Item $SdkPath)
    }
    $downloads = Join-Path $env:USERPROFILE "Downloads"
    $candidates = Get-ChildItem -Path $downloads -File |
        Where-Object {
            $_.Name -match "samsung.*health.*data" -and
            ($_.Extension -eq ".zip" -or $_.Extension -eq ".aar")
        } |
        Sort-Object LastWriteTime -Descending
    if (-not $candidates) {
        throw ("No Samsung Health Data SDK zip/AAR in " +
            "$downloads. Download v1.1.0 from " +
            "https://developer.samsung.com/health/data/process.html " +
            "(Samsung account sign-in), then run this again.")
    }
    return $candidates[0]
}

$sdkFile = Find-SdkFile
Write-Host "SDK file: $($sdkFile.FullName)"

$aarPath = $null
if ($sdkFile.Extension -eq ".aar") {
    $aarPath = $sdkFile.FullName
} else {
    $tempDir = Join-Path $env:TEMP ("livebridge-sdk-" +
        [guid]::NewGuid().ToString("N"))
    Expand-Archive -Path $sdkFile.FullName `
        -DestinationPath $tempDir -Force
    $aar = Get-ChildItem -Path $tempDir -Recurse -File `
        -Filter "samsung-health-data-api-*.aar" |
        Sort-Object Name -Descending |
        Select-Object -First 1
    if (-not $aar) {
        throw ("No samsung-health-data-api-*.aar inside " +
            "$($sdkFile.Name); is this the Data SDK zip?")
    }
    $aarPath = $aar.FullName
}

# Verify it really is the Data SDK AAR (classes.jar
# inside), not a renamed file.
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($aarPath)
try {
    $hasClasses = $zip.Entries |
        Where-Object { $_.FullName -eq "classes.jar" }
    if (-not $hasClasses) {
        throw "$aarPath has no classes.jar; not a valid AAR."
    }
} finally {
    $zip.Dispose()
}

$dest = Join-Path $libsDir (Split-Path -Leaf $aarPath)
Copy-Item -Path $aarPath -Destination $dest -Force
Write-Host "Installed: $dest"
Write-Host ""
Write-Host "Now rebuild and reinstall:"
Write-Host "  cd /d $repoRoot"
Write-Host "  D:\src\flutter\bin\flutter build apk --release"
Write-Host "  adb install -r `"$repoRoot\build\app\outputs\flutter-apk\app-release.apk`""
Write-Host ""
Write-Host "The build log must print: Samsung Health Data SDK AAR included"
Write-Host "Then enable Developer Mode for Data Read in Samsung Health"
Write-Host "(Settings > About > tap version 10 times) and open Now Brief."

param(
    [string]$Apk = "",
    [string]$Sums = "",
    [switch]$WriteSums
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $PSCommandPath)

if (-not $Apk) {
    $Apk = Get-ChildItem (Join-Path $root "build") -Filter "*.apk" -File |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Apk -or -not (Test-Path $Apk)) { throw "No APK found. Pass -Apk <path>." }
$apkItem = Get-Item $Apk

function Fail([string]$message) { throw "VERIFY FAILED: $message" }

# The version is written once, in android/version.properties. A build or a download with a
# different version is a different artifact, not a warning.
$propsFile = Join-Path $root "android\version.properties"
if (-not (Test-Path $propsFile)) { Fail "missing $propsFile" }
$props = @{}
foreach ($line in Get-Content $propsFile) {
    if ($line -match "^\s*#") { continue }
    if ($line -match "^\s*([^=]+)=(.*)$") { $props[$matches[1].Trim()] = $matches[2].Trim() }
}
$expectedCode = $props["versionCode"]
$expectedVersion = $props["versionName"]
if (-not $expectedCode -or -not $expectedVersion) { Fail "version.properties needs versionCode and versionName" }

"APK      $($apkItem.FullName)"
"SIZE     $($apkItem.Length) bytes"
"EXPECTED $expectedVersion ($expectedCode)"

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME }
    elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
    else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
if (-not (Test-Path $sdk)) { Fail "Android SDK not found. Set ANDROID_HOME." }
$buildTools = Get-ChildItem (Join-Path $sdk "build-tools") -Directory -ErrorAction SilentlyContinue |
    Sort-Object { [version]($_.Name -replace "[^0-9.]", "") } -Descending
$apksigner = $buildTools | ForEach-Object { Join-Path $_.FullName "apksigner.bat" } |
    Where-Object { Test-Path $_ } | Select-Object -First 1
$aapt = $buildTools | ForEach-Object { Join-Path $_.FullName "aapt2.exe" } |
    Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $apksigner) { Fail "apksigner not found under $sdk\build-tools" }

# --- package identity ----------------------------------------------------------------
if (-not $aapt) { Fail "aapt2 not found under $sdk\build-tools" }
$badging = & $aapt dump badging $Apk 2>&1
$package = ($badging | Select-String -Pattern "^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'").Matches
if ($package.Count -eq 0) { Fail "aapt2 could not read the package header" }
$name = $package[0].Groups[1].Value
$code = $package[0].Groups[2].Value
$version = $package[0].Groups[3].Value
"PACKAGE  $name"
"VERSION  $version ($code)"
if ($name -ne "ai.opencode.infinite") { Fail "unexpected package id $name" }
if ($code -ne $expectedCode) { Fail "versionCode $code, expected $expectedCode" }
if ($version -ne $expectedVersion) { Fail "versionName $version, expected $expectedVersion" }

$sdkLine = ($badging | Select-String -Pattern "^sdkVersion:'(\d+)'").Matches
if ($sdkLine.Count -gt 0) { "MINSDK   $($sdkLine[0].Groups[1].Value)" }

$abis = ($badging | Select-String -Pattern "^native-code: (.+)$").Matches
if ($abis.Count -eq 0) { Fail "APK has no native payloads" }
$abiValue = $abis[0].Groups[1].Value.Trim().Trim("'")
"ABIS     $abiValue"
foreach ($abi in ($abiValue -split " ")) {
    if ($abi -ne "arm64-v8a" -and $abi -ne "x86_64") { Fail "unexpected ABI $abi" }
}

if (($badging | Select-String -Pattern "^application-debuggable" -Quiet)) {
    Fail "release APK is marked debuggable"
}

# --- signature -----------------------------------------------------------------------
$signature = & $apksigner verify --print-certs $Apk 2>&1
if ($LASTEXITCODE -ne 0) {
    $signature | ForEach-Object { "  $_" }
    Fail "apksigner rejected the APK signature"
}
$signers = $signature | Select-String -Pattern "^Signer #\d+ certificate DN: (.+)$"
if ($signers.Count -eq 0) { Fail "apksigner found no signer certificate" }
foreach ($match in $signers) { "SIGNER   $($match.Matches[0].Groups[1].Value)" }
foreach ($line in $signature | Select-String -Pattern "^Signer #\d+ certificate SHA-256 digest: (.+)$") {
    "CERT SHA $($line.Matches[0].Groups[1].Value)"
}

# --- native payloads ----------------------------------------------------------------
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($apkItem.FullName)
try {
    $entries = @{}
    foreach ($entry in $zip.Entries) { $entries[$entry.FullName] = $entry }

    $required = @(
        "lib/arm64-v8a/libopencode.so",
        "lib/arm64-v8a/liboci_engine.so",
        "lib/arm64-v8a/libwireproxy.so",
        "lib/arm64-v8a/librg.so",
        "classes.dex",
        "AndroidManifest.xml"
    )
    foreach ($path in $required) {
        if (-not $entries.ContainsKey($path)) { Fail "missing $path" }
    }

    # Every shipped .so must be ELF for AArch64 (e_machine 183) or the app dies on load.
    foreach ($path in $required | Where-Object { $_.EndsWith(".so") }) {
        $stream = $entries[$path].Open()
        try {
            $header = New-Object byte[] 20
            $read = $stream.Read($header, 0, $header.Length)
            if ($read -lt 20) { Fail "$path is truncated" }
        } finally {
            $stream.Dispose()
        }
        if ($header[0] -ne 0x7F -or $header[1] -ne 0x45 -or $header[2] -ne 0x4C -or $header[3] -ne 0x46) {
            Fail "$path is not an ELF binary"
        }
        $machine = $header[18] -bor ($header[19] -shl 8)
        if ($machine -ne 183) { Fail "$path is ELF machine $machine, expected 183 (AArch64)" }
        $size = [math]::Round($entries[$path].Length / 1MB, 1)
        "LIB      $path ($size MB)"
    }

    if ($entries.ContainsKey("lib/x86_64/libopencode.so")) {
        Fail "APK also carries x86_64 payloads; a phone-only build should not"
    }
} finally {
    $zip.Dispose()
}

# --- checksum -----------------------------------------------------------------------
$sha = (Get-FileHash $apkItem.FullName -Algorithm SHA256).Hash.ToLower()
"SHA256   $sha"

if (-not $Sums -and -not $WriteSums) {
    $candidate = Join-Path $apkItem.DirectoryName "SHA256SUMS"
    if (Test-Path $candidate) { $Sums = $candidate }
}
if ($Sums) {
    if (-not (Test-Path $Sums)) { Fail "checksum manifest $Sums does not exist" }
    $line = Get-Content $Sums | Where-Object { $_ -match [regex]::Escape($apkItem.Name) } | Select-Object -First 1
    if (-not $line) { Fail "$Sums has no entry for $($apkItem.Name)" }
    $published = ($line -split "\s+")[0].ToLower()
    if ($published -ne $sha) { Fail "SHA256 in $Sums does not match the APK" }
    "CHECKSUM matches $Sums"
}

if ($WriteSums) {
    $sumFile = Join-Path $apkItem.DirectoryName "SHA256SUMS"
    "$sha  $($apkItem.Name)" | Set-Content $sumFile -Encoding ascii
    "WROTE    $sumFile"
}

"OK"

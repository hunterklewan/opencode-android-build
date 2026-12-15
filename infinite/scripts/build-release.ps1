param(
    [ValidateSet("arm64-v8a", "x86_64")]
    [string]$Abi = "arm64-v8a",
    [switch]$SkipEngine
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $PSCommandPath)
$android = Join-Path $root "android"
$web = Join-Path $root "web"

if ($Abi -eq "arm64-v8a") {
    $opencodeTarget = "linux-arm64-android"
    $rustTarget = "aarch64-linux-android"
} else {
    $opencodeTarget = "linux-x64-android"
    $rustTarget = "x86_64-linux-android"
}

function Require-Command([string]$Name) {
    $command = Get-Command $Name -ErrorAction SilentlyContinue
    if (-not $command) { throw "$Name is required but was not found in PATH." }
    return $command.Source
}

$bun = Require-Command "bun"
$cargo = Require-Command "cargo"

$gradle = Get-Command "gradle" -ErrorAction SilentlyContinue
if (-not $gradle) {
    $wrapper = Join-Path $android "gradlew.bat"
    if (Test-Path $wrapper) { $gradle = $wrapper } else { throw "Gradle was not found. Install Gradle 8.7+ or keep android/gradlew.bat." }
}

$jni = Join-Path $android "app\src\main\jniLibs\$Abi"
New-Item -ItemType Directory -Force -Path $jni | Out-Null

if (-not $SkipEngine) {
    "== Web UI + server ($Abi)"
    Push-Location (Join-Path $web "packages\cli")
    try {
        $env:OPENCODE_CHANNEL = "prod"
        $env:OPENCODE_VERSION = "2.4.4"
        $env:OPENCODE_TARGET = $opencodeTarget
        & $bun run script/build.ts --skip-install "--outdir=dist-$opencodeTarget"
        if ($LASTEXITCODE -ne 0) { throw "The CLI build failed." }
        $built = Join-Path (Get-Location) "dist-$opencodeTarget\cli-$opencodeTarget\bin\opencode"
        if (-not (Test-Path $built)) { throw "The CLI build did not produce $built." }
        Copy-Item $built (Join-Path $jni "libopencode.so") -Force
    } finally {
        Pop-Location
    }

    "== Engine JNI ($rustTarget)"
    Push-Location (Join-Path $android "engine-jni")
    try {
        & $cargo build --release "--target" $rustTarget
        if ($LASTEXITCODE -ne 0) { throw "The engine JNI build failed." }
        $engine = Join-Path (Get-Location) "target\$rustTarget\release\liboci_engine.so"
        Copy-Item $engine (Join-Path $jni "liboci_engine.so") -Force
    } finally {
        Pop-Location
    }
}

foreach ($payload in @("libopencode.so", "liboci_engine.so", "libwireproxy.so", "librg.so")) {
    if (-not (Test-Path (Join-Path $jni $payload))) {
        "MISSING $payload in android\app\src\main\jniLibs\$Abi - build it and copy it there before packaging."
    }
}

"== APK"
$propsFile = Join-Path $android "version.properties"
if (-not (Test-Path $propsFile)) { throw "missing $propsFile" }
$props = @{}
foreach ($line in Get-Content $propsFile) {
    if ($line -match "^\s*#") { continue }
    if ($line -match "^\s*([^=]+)=(.*)$") { $props[$matches[1].Trim()] = $matches[2].Trim() }
}
$versionName = $props["versionName"]
if (-not $versionName) { throw "version.properties needs versionName" }
Push-Location $android
try {
    if ($Abi -eq "arm64-v8a") {
        & $gradle ":app:assembleRelease" "-Parm64Only" "--console=plain"
    } else {
        & $gradle ":app:assembleDebug" "--console=plain"
    }
    if ($LASTEXITCODE -ne 0) { throw "The Gradle build failed." }
} finally {
    Pop-Location
}

$apk = if ($Abi -eq "arm64-v8a") {
    Join-Path $android "app\build\outputs\apk\release\app-release.apk"
} else {
    Join-Path $android "app\build\outputs\apk\debug\app-debug.apk"
}
if (-not (Test-Path $apk)) { throw "Gradle did not produce $apk." }

$dist = Join-Path $root "dist"
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$name = if ($Abi -eq "arm64-v8a") { "OpenCode-Infinite-$versionName-arm64.apk" } else { "OpenCode-Infinite-$versionName-x86_64-debug.apk" }
$destination = Join-Path $dist $name
Copy-Item $apk $destination -Force
$hash = (Get-FileHash $destination -Algorithm SHA256).Hash.ToLower()
"$hash  $name" | Set-Content (Join-Path $dist "SHA256SUMS") -Encoding ascii

if ($Abi -eq "arm64-v8a") {
    "== VERIFY"
    & (Join-Path $root "scripts\verify-apk.ps1") -Apk $destination -WriteSums
    if ($LASTEXITCODE -ne 0) { throw "APK verification failed." }
}

"BUILT $destination"
Get-Content (Join-Path $dist "SHA256SUMS")

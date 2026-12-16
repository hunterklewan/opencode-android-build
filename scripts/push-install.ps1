param(
    [string]$Apk = "",
    [string]$Serial = ""
)

$ErrorActionPreference = "Continue"
$root = Split-Path -Parent (Split-Path -Parent $PSCommandPath)

function Find-Adb {
    $candidates = @()
    if ($env:ANDROID_HOME) { $candidates += Join-Path $env:ANDROID_HOME "platform-tools\adb.exe" }
    if ($env:ANDROID_SDK_ROOT) { $candidates += Join-Path $env:ANDROID_SDK_ROOT "platform-tools\adb.exe" }
    if ($env:LOCALAPPDATA) { $candidates += Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe" }
    foreach ($candidate in $candidates) { if (Test-Path $candidate) { return $candidate } }
    $onPath = Get-Command adb -ErrorAction SilentlyContinue
    if ($onPath) { return $onPath.Source }
    throw "adb was not found. Install Android platform-tools or set ANDROID_HOME."
}

$adb = Find-Adb
if (-not $Apk) {
    $Apk = Get-ChildItem (Join-Path $root "dist") -Filter "OpenCode-Infinite-*.apk" -File |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Apk -or -not (Test-Path $Apk)) { throw "No APK found. Pass -Apk <path> or put one in dist/." }
$apk = (Get-Item $Apk).FullName
$expected = (Get-Item $apk).Length
$localHash = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower()

$props = @{}
$propsFile = Join-Path $root "android\version.properties"
if (Test-Path $propsFile) {
    foreach ($line in Get-Content $propsFile) {
        if ($line -match "^\s*#") { continue }
        if ($line -match "^\s*([^=]+)=(.*)$") { $props[$matches[1].Trim()] = $matches[2].Trim() }
    }
}
$expectedVersion = $props["versionName"]

# A streamed `adb install` dies with a flaky wireless transport halfway through. Push fixed-size
# chunks, verify each by size, assemble on the device, check the SHA-256, then install.
$chunks = Join-Path ([System.IO.Path]::GetTempPath()) "opencode-source-chunks"
$remote = "/data/local/tmp"
New-Item -ItemType Directory -Force -Path $chunks | Out-Null
Get-ChildItem $chunks -File | Remove-Item -Force

$input = [System.IO.File]::OpenRead($apk)
$buffer = New-Object byte[] (8MB)
$index = 0
while (($read = $input.Read($buffer, 0, $buffer.Length)) -gt 0) {
    $out = [System.IO.File]::OpenWrite((Join-Path $chunks ('part{0:D2}' -f $index)))
    $out.Write($buffer, 0, $read)
    $out.Close()
    $index++
}
$input.Close()
"CHUNKS $index for $expected bytes"

function Get-Device {
    $lines = & $adb devices
    $ready = @()
    foreach ($line in $lines) {
        if ($line -match '^(\S+)\s+device$') { $ready += $Matches[1] }
    }
    if ($ready.Count -eq 0) { return $null }
    $mdns = $ready | Where-Object { $_ -like '*_adb-tls-connect._tcp' } | Select-Object -First 1
    if ($mdns) { return $mdns }
    return $ready[0]
}

function Wait-Device {
    if ($Serial) { return $Serial }
    for ($i = 0; $i -lt 30; $i++) {
        $found = Get-Device
        if ($found) { return $found }
        $service = & $adb mdns services 2>&1 | Select-String -Pattern '_adb-tls-connect\._tcp'
        if ($service) {
            $address = ($service.ToString() -split '\s+')[-1]
            & $adb connect $address 2>&1 | Out-Null
        }
        Start-Sleep -Seconds 3
    }
    return $null
}

$device = Wait-Device
if (-not $device) { throw "No device. Enable wireless debugging and pair first." }
"USING $device"

foreach ($part in (Get-ChildItem $chunks -File | Sort-Object Name)) {
    $name = "oci-" + $part.Name
    $size = $part.Length
    $pushed = $false
    for ($try = 1; $try -le 25 -and -not $pushed; $try++) {
        $device = Get-Device
        if (-not $device) { $device = Wait-Device }
        if (-not $device) { continue }
        $remoteSize = (& $adb -s $device shell "stat -c %s $remote/$name 2>/dev/null" 2>&1 | Out-String).Trim()
        if ($remoteSize -eq "$size") { $pushed = $true; break }
        & $adb -s $device push $part.FullName "$remote/$name" 2>&1 | Out-Null
        $remoteSize = (& $adb -s $device shell "stat -c %s $remote/$name 2>/dev/null" 2>&1 | Out-String).Trim()
        if ($remoteSize -eq "$size") { $pushed = $true }
        else { Start-Sleep -Seconds 2 }
    }
    "PART $name $(if ($pushed) { 'ok' } else { 'FAILED' })"
    if (-not $pushed) { throw "Chunk $name did not arrive intact." }
}

$device = Get-Device
if (-not $device) { $device = Wait-Device }
if (-not $device) { throw "Device disappeared before assembly." }
"ASSEMBLING on $device"
& $adb -s $device shell "cat $remote/oci-part* > $remote/oci-install.apk" 2>&1 | Out-Null
$apkSize = (& $adb -s $device shell "stat -c %s $remote/oci-install.apk" 2>&1 | Out-String).Trim()
"APK SIZE $apkSize"
if ($apkSize -ne "$expected") { throw "Assembled APK is $apkSize bytes, expected $expected." }

# Size catches truncation; the hash catches a corrupted chunk that still added up to the right
# length. toybox has sha256sum on every supported Android release.
$remoteHash = (& $adb -s $device shell "sha256sum $remote/oci-install.apk" 2>&1 | Out-String).Trim().Split(' ')[0].ToLower()
"APK SHA256 $remoteHash"
if ($remoteHash -ne $localHash) { throw "Assembled APK SHA-256 does not match $localHash." }

"INSTALLING"
$install = (& $adb -s $device shell pm install -r "$remote/oci-install.apk" 2>&1 | Out-String).Trim()
$install
if ($LASTEXITCODE -ne 0 -or $install -notmatch "Success") { throw "pm install failed." }
$version = (& $adb -s $device shell dumpsys package ai.opencode.infinite 2>&1 | Select-String -Pattern 'versionName=(\S+)' | Select-Object -First 1)
"VERSION $version"
if ($expectedVersion -and $version -and ($version.ToString() -notmatch [regex]::Escape($expectedVersion))) {
    throw "Installed version does not match $expectedVersion."
}
& $adb -s $device shell "rm -f $remote/oci-part* $remote/oci-install.apk" 2>&1 | Out-Null
"DONE"

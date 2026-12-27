# Build the pinned VIIPER source with just the gamepad USB interface.
# Requires Go 1.27.1+ and a Windows x64 C compiler (e.g. LLVM-MinGW).
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot '../app/build/host-deps'
$src = Join-Path $root 'viiper-src'
$revision = '25515e1ef405f189b73d5e2707a4fbb0798e9110'
if (!(Test-Path "$src/.git")) {
    git clone --depth 1 --branch v1.0.1 https://github.com/DualSenseClient/VIIPER.git $src
    if ($LASTEXITCODE) { throw 'VIIPER clone failed' }
}
if ((git -C $src rev-parse HEAD) -ne $revision) { throw 'Unexpected VIIPER revision' }
$archive = Join-Path $root 'VIIPER-v1.0.1.zip'
git -C $src archive --format=zip --output=$archive $revision
if ($LASTEXITCODE) { throw 'VIIPER source export failed' }
$work = Join-Path $root 'hid-build'
Expand-Archive -LiteralPath $archive -DestinationPath $work -Force
$path = Join-Path $work 'device/dualsense/descriptor.go'
$go = Get-Content -LiteralPath $path -Raw
$original = 'return append(audioInterfaces(), hidIF)'
if (!$go.Contains($original)) { throw 'Missing VIIPER interface list' }
# A composite DualSense adds UAC playback and recording devices. The helper
# only relays HID, so Windows should never see or select those endpoints.
$go.Replace($original, "hidIF.Descriptor.BInterfaceNumber = 0`n`treturn []usb.InterfaceConfig{hidIF}") |
    Set-Content -LiteralPath $path -Encoding utf8NoBOM -NoNewline
$out = Join-Path $root 'lib/libVIIPER.dll'
Push-Location $work
$oldCgo = $env:CGO_ENABLED
try {
    $env:CGO_ENABLED = '1'
    go build -mod=readonly -trimpath -buildvcs=false -buildmode=c-shared -ldflags '-s -w' -o $out ./lib/viiper
    if ($LASTEXITCODE) { throw 'VIIPER HID-only build failed' }
} finally {
    $env:CGO_ENABLED = $oldCgo
    Pop-Location
}

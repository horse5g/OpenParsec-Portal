param([string]$Destination = (Join-Path $PSScriptRoot "../.."))
$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot/.."
$lib = 'app/build/host-deps/lib'
$out = 'app/build/PC-single'
New-Item -ItemType Directory -Force $lib | Out-Null
$url = 'https://github.com/DualSenseClient/VIIPER/releases/download/v1.0.1/libVIIPER-windows-amd64.zip'
$zip = 'app/build/host-deps/lib.zip'
if (!(Test-Path $zip)) { Invoke-WebRequest $url -OutFile $zip }
if ((Get-FileHash $zip).Hash -ne 'ac1281fea5663e20b554df0d2abf0868b2223ce664465a4b02cf74b3f1c470a9') {
    throw 'Unexpected libVIIPER archive digest'
}
Expand-Archive $zip -DestinationPath $lib -Force
& "$PSScriptRoot/build-hid.ps1"
dotnet publish host -c Release --self-contained true -r win-x64 -o $out -p:DebugType=None -p:PublishSingleFile=true -p:EnableCompressionInSingleFile=true
if ($LASTEXITCODE) { throw 'Publish failed' }
if (Test-Path "$out/libVIIPER.dll") { throw 'Unexpected loose DLL. Check the native single-file publishing settings.' }
Copy-Item host/README.txt -Destination $out
New-Item -ItemType Directory -Force "$out/source/host" | Out-Null
Copy-Item host/*.cs,host/*.csproj,host/build.ps1,host/build-hid.ps1,host/README.txt -Destination "$out/source/host"
Copy-Item app/build/host-deps/VIIPER-v1.0.1.zip -Destination "$out/source"
Copy-Item LICENSE -Destination "$out/source"
New-Item -ItemType Directory -Force -Path $Destination | Out-Null
Copy-Item "$out/PortalDualSense.exe" -Destination "$Destination/PortalDualSense.exe" -Force
Compress-Archive -Path "$out/PortalDualSense.exe","$out/README.txt","$out/LICENSE","$out/licenses.txt","$out/source" -DestinationPath "$Destination/PortalDualSense-win-x64.zip" -Force

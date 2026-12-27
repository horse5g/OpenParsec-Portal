param(
    [string]$Destination = (Join-Path $PSScriptRoot "../.."),
    [ValidateSet('Both','Standalone','Lite')][string]$Variant = 'Both'
)
$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot/.."
$lib = 'app/build/host-deps/lib'
New-Item -ItemType Directory -Force $lib | Out-Null
$url = 'https://github.com/DualSenseClient/VIIPER/releases/download/v1.0.1/libVIIPER-windows-amd64.zip'
$zip = 'app/build/host-deps/lib.zip'
if (!(Test-Path $zip)) { Invoke-WebRequest $url -OutFile $zip }
if ((Get-FileHash $zip).Hash -ne 'ac1281fea5663e20b554df0d2abf0868b2223ce664465a4b02cf74b3f1c470a9') {
    throw 'Unexpected libVIIPER archive digest'
}
Expand-Archive $zip -DestinationPath $lib -Force
& "$PSScriptRoot/build-hid.ps1"
New-Item -ItemType Directory -Force -Path $Destination | Out-Null

function Publish-Companion([bool]$Standalone) {
    $out = if ($Standalone) { 'app/build/PC-single' } else { 'app/build/PC-lite' }
    $name = if ($Standalone) { 'PortalDualSense' } else { 'PortalDualSense-Lite' }
    $publish = @('publish','host','-c','Release','-r','win-x64','-o',$out,
        '-p:DebugType=None','-p:PublishSingleFile=true','-p:EnableCompressionInSingleFile=false')
    if ($Standalone) {
        $publish += '--self-contained','true'
    } else {
        # Prefer .NET Desktop 10 and allow the next installed major if 10 is absent.
        $publish += '--self-contained','false','-p:RollForward=Major'
    }
    dotnet @publish
    if ($LASTEXITCODE) { throw "Publish failed for $name" }
    if (Test-Path "$out/libVIIPER.dll") { throw "Unexpected loose controller library in $out" }

    Copy-Item host/README.txt -Destination $out
    New-Item -ItemType Directory -Force "$out/source/host" | Out-Null
    Copy-Item host/*.cs,host/*.csproj,host/*.xaml,host/*.manifest,host/build.ps1,host/build-hid.ps1,host/README.txt -Destination "$out/source/host"
    Copy-Item app/build/host-deps/VIIPER-v1.0.1.zip -Destination "$out/source"
    Copy-Item LICENSE -Destination "$out/source"
    $exe = Join-Path $Destination "$name.exe"
    Copy-Item "$out/PortalDualSense.exe" -Destination $exe -Force
    Compress-Archive -Path $exe,"$out/README.txt","$out/LICENSE","$out/licenses.txt","$out/source" -DestinationPath "$Destination/$name-win-x64.zip" -Force
}

if ($Variant -ne 'Lite') { Publish-Companion $true }
if ($Variant -ne 'Standalone') { Publish-Companion $false }

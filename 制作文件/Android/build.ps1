param([string]$Sdk = "C:\dev\android-sdk")
$ErrorActionPreference="Stop"
$homePath=(Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$workDir=Join-Path $homePath 'work'
$deliver=(Get-ChildItem $homePath -Directory | Where-Object { Test-Path -Path "$($_.FullName)\02_FindX8Ultra_*.mp4" } | Select-Object -First 1).FullName
if (!$deliver) { throw 'Render the phone edition first.' }
$tools=Join-Path $Sdk 'build-tools\35.0.0'
$jarPath=Join-Path $Sdk 'platforms\android-36\android.jar'
$stage=Join-Path $workDir 'apk'
function Assert-InkBuild {
    if ($LASTEXITCODE -ne 0) { throw "Android build failed with code $LASTEXITCODE" }
}
New-Item -ItemType Directory -Force -Path $stage | Out-Null
Push-Location -LiteralPath $stage
try {
    New-Item -ItemType Directory -Path 'res','res\drawable-nodpi','res\raw','gen','src','classes','dex' -Force | Out-Null
    Copy-Item -Path "$PSScriptRoot\res\*" -Destination 'res' -Recurse -Force
    Copy-Item -Path "$PSScriptRoot\src\*.java" -Destination 'src' -Force
    Copy-Item -LiteralPath "$PSScriptRoot\AndroidManifest.xml" -Destination 'AndroidManifest.xml' -Force
    Copy-Item -Path "$deliver\02_FindX8Ultra_*.mp4" -Destination 'res\raw\river.mp4' -Force
    foreach ($name in 'depth.png','icon.png','thumb.jpg','still.jpg') {
        $asset=Join-Path $workDir $name
        if (!(Test-Path -LiteralPath $asset)) { $asset=Join-Path "$PSScriptRoot\art" $name }
        Copy-Item -LiteralPath $asset -Destination 'res\drawable-nodpi' -Force
    }
    & "$tools\aapt2.exe" compile --dir res -o resources.zip
    Assert-InkBuild
    & "$tools\aapt2.exe" link -o base.apk -I $jarPath --manifest AndroidManifest.xml --java gen -0 mp4 resources.zip
    Assert-InkBuild
    $inputs=Get-ChildItem -Path 'src','gen' -Recurse -Filter '*.java' | ForEach-Object { $_.FullName.Substring($stage.Length+1) }
    & javac -encoding UTF-8 -source 8 -target 8 -classpath $jarPath -d classes @inputs
    Assert-InkBuild
    & jar cf program.jar -C classes .
    Assert-InkBuild
    & "$tools\d8.bat" --release --min-api 26 --lib $jarPath --output dex program.jar
    Assert-InkBuild
    Copy-Item -LiteralPath 'dex\classes.dex' -Destination 'classes.dex' -Force
    & "$tools\aapt.exe" add base.apk classes.dex
    Assert-InkBuild
    & "$tools\zipalign.exe" -f -p 4 base.apk aligned.apk
    Assert-InkBuild
    # A one-build local test signature. Never use a production or personal key.
    $env:INK_TEST_PASSWORD=[Guid]::NewGuid().ToString('N')
    $store="ink-$([Guid]::NewGuid().ToString('N')).p12"
    try {
        & keytool -genkeypair -noprompt -storetype PKCS12 -keystore $store -alias preview -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=Ink Falls Local Preview" -storepass:env INK_TEST_PASSWORD
        Assert-InkBuild
        & "$tools\apksigner.bat" sign --ks $store --ks-pass env:INK_TEST_PASSWORD --v4-signing-enabled false --out Tingpu.apk aligned.apk
        Assert-InkBuild
    } finally {
        if(Test-Path -LiteralPath $store) { Remove-Item -LiteralPath $store -Force }
        Remove-Item -LiteralPath 'Env:\INK_TEST_PASSWORD' -ErrorAction SilentlyContinue
    }
    & "$tools\apksigner.bat" verify --verbose Tingpu.apk
    Assert-InkBuild
    & "$tools\zipalign.exe" -c 4 Tingpu.apk
    Assert-InkBuild
    & "$tools\aapt.exe" dump permissions Tingpu.apk
    Assert-InkBuild
    Copy-Item -LiteralPath 'Tingpu.apk' -Destination "$deliver\Tingpu.apk" -Force
    Get-FileHash -LiteralPath 'Tingpu.apk' -Algorithm SHA256 | Format-List
} finally { Pop-Location }

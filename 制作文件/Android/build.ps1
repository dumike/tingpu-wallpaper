param(
    [string]$Sdk = "C:\dev\android-sdk",
    [string]$Keystore = "$env:USERPROFILE\.tingpu-release\tingpu-release.p12",
    [string]$Alias = "tingpu",
    [string]$PasswordFile = "$env:USERPROFILE\.tingpu-release\keystore.pass",
    [switch]$TemporaryKey
)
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
    foreach ($dir in 'res','gen','src','classes','dex') {
        if (Test-Path -LiteralPath $dir) { Remove-Item -LiteralPath $dir -Recurse -Force }
    }
    foreach ($f in 'resources.zip','base.apk','aligned.apk','program.jar','classes.dex','Tingpu.apk') {
        if (Test-Path -LiteralPath $f) { Remove-Item -LiteralPath $f -Force }
    }
    New-Item -ItemType Directory -Path 'res','res\drawable-nodpi','res\raw','gen','src','classes','dex' -Force | Out-Null
    Copy-Item -Path "$PSScriptRoot\res\*" -Destination 'res' -Recurse -Force
    Copy-Item -Path "$PSScriptRoot\src\*.java" -Destination 'src' -Force
    Copy-Item -LiteralPath "$PSScriptRoot\AndroidManifest.xml" -Destination 'AndroidManifest.xml' -Force
    Copy-Item -Path "$deliver\02_FindX8Ultra_*.mp4" -Destination 'res\raw\river.mp4' -Force
    foreach ($name in 'depth.png','matte.png','mist.jpg','icon.png','thumb.jpg','still.jpg') {
        $asset=Join-Path "$PSScriptRoot\art" $name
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

    $usePersistent = (!$TemporaryKey) -and (Test-Path -LiteralPath $Keystore) -and ($env:TINGPU_STORE_PASS -or (Test-Path -LiteralPath $PasswordFile))
    $tempStore = $null
    try {
        if ($usePersistent) {
            $env:INK_SIGN_PASS = if ($env:TINGPU_STORE_PASS) { $env:TINGPU_STORE_PASS } else { (Get-Content -Raw -LiteralPath $PasswordFile).Trim() }
            Write-Host "Signing with persistent release keystore: $Keystore (alias: $Alias)"
            & "$tools\apksigner.bat" sign --ks $Keystore --ks-key-alias $Alias --ks-pass env:INK_SIGN_PASS --v4-signing-enabled false --out Tingpu.apk aligned.apk
            Assert-InkBuild
        } else {
            Write-Warning "Persistent keystore not found; signing with a disposable local test key (cannot overwrite release installs)."
            $env:INK_SIGN_PASS=[Guid]::NewGuid().ToString('N')
            $tempStore="ink-$([Guid]::NewGuid().ToString('N')).p12"
            & keytool -genkeypair -noprompt -storetype PKCS12 -keystore $tempStore -alias preview -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=Ink Falls Local Preview" -storepass:env INK_SIGN_PASS
            Assert-InkBuild
            & "$tools\apksigner.bat" sign --ks $tempStore --ks-pass env:INK_SIGN_PASS --v4-signing-enabled false --out Tingpu.apk aligned.apk
            Assert-InkBuild
        }
    } finally {
        if ($tempStore -and (Test-Path -LiteralPath $tempStore)) { Remove-Item -LiteralPath $tempStore -Force }
        Remove-Item -LiteralPath 'Env:\INK_SIGN_PASS' -ErrorAction SilentlyContinue
    }
    & "$tools\apksigner.bat" verify --verbose --print-certs Tingpu.apk
    Assert-InkBuild
    & "$tools\zipalign.exe" -c 4 Tingpu.apk
    Assert-InkBuild
    & "$tools\aapt.exe" dump permissions Tingpu.apk
    Assert-InkBuild
    Copy-Item -LiteralPath 'Tingpu.apk' -Destination "$deliver\Tingpu.apk" -Force
    Get-FileHash -LiteralPath 'Tingpu.apk' -Algorithm SHA256 | Format-List
} finally { Pop-Location }

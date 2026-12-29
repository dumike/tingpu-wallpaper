param(
    [Parameter(Mandatory=$true)][string]$Version,
    [Parameter(Mandatory=$true)][int]$VersionCode,
    [string]$Notes = "",
    [string]$Repo = "dumike/tingpu-wallpaper",
    [string]$Sdk = "C:\dev\android-sdk",
    [switch]$IncludeVideos
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$manifest = Join-Path $PSScriptRoot 'AndroidManifest.xml'
$tag = if ($Version.StartsWith('v')) { $Version } else { "v$Version" }
$verName = $tag.TrimStart('v','V')

Push-Location -LiteralPath $root
try {
    # 1. Update AndroidManifest.xml versionCode & versionName
    $xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $manifest
    $xml = [regex]::Replace($xml, 'android:versionCode="\d+"', "android:versionCode=`"$VersionCode`"")
    $xml = [regex]::Replace($xml, 'android:versionName="[^"]+"', "android:versionName=`"$verName`"")
    [System.IO.File]::WriteAllText($manifest, $xml, [System.Text.UTF8Encoding]::new($false))

    # 2. Build signed APK with persistent release keystore
    & "$PSScriptRoot\build.ps1" -Sdk $Sdk
    if ($LASTEXITCODE -ne 0) { throw "APK build failed" }

    # 3. Refresh SHA256.txt
    $targets = @(
        '成品/01_FindX8Ultra_景深循环_6s.mp4',
        '成品/02_FindX8Ultra_定机位循环_3s.mp4',
        '成品/03_水墨剑客_4K_2160x3840.mp4',
        '成品/04_兼容版_1080x1920.mp4',
        '成品/05_锁屏静帧_1440x3168.jpg',
        '成品/Tingpu.apk',
        '连续两轮预览.mp4'
    )
    $lines = foreach ($rel in $targets) {
        $h = (Get-FileHash -LiteralPath (Join-Path $root $rel) -Algorithm SHA256).Hash.ToLowerInvariant()
        "$h  $rel"
    }
    [System.IO.File]::WriteAllText((Join-Path $root 'SHA256.txt'), ($lines -join "`n") + "`n", [System.Text.UTF8Encoding]::new($false))

    $apkHash = (Get-FileHash -LiteralPath (Join-Path $root '成品\Tingpu.apk') -Algorithm SHA256).Hash.ToLowerInvariant()
    $body = if ($Notes) { "$Notes`n`n" } else { "《听瀑》$tag 发布。`n`n" }
    $body += "### 安装包校验`n- ``Tingpu.apk`` SHA-256: ``$apkHash```n`n已安装旧版（v2.1.0+ 固定签名）可在应用右上角直接点击「检查更新」覆盖升级。"

    # 4. Commit, tag, push, and publish GitHub Release
    git add -A
    git commit -m "release: $tag (versionCode $VersionCode)"
    git tag -a $tag -m "Tingpu $tag"
    git push origin main --follow-tags

    $assets = @('成品/Tingpu.apk', 'SHA256.txt')
    if ($IncludeVideos) {
        $assets += @('成品/01_FindX8Ultra_景深循环_6s.mp4', '听瀑-FindX8Ultra.zip')
    }
    & gh release create $tag @assets --repo $Repo --title "听瀑 $tag" --notes $body
    if ($LASTEXITCODE -ne 0) { throw "gh release create failed" }
    Write-Host "Published release $tag on https://github.com/$Repo/releases/tag/$tag"
} finally {
    Pop-Location
}

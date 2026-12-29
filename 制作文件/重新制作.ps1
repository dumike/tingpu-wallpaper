# -MotionOnly reads 03 directly and leaves 02/03/04/05 untouched.
param(
    [string]$Video = "$env:USERPROFILE\Downloads\iOS景深壁纸水墨剑客瀑布墨黑群山飞瀑楼阁孤身剑客立在岩石上顶部雾气特意留白锁屏时间叠上去刚刚好静态.mp4",
    [switch]$MotionOnly
)
$ErrorActionPreference = 'Stop'
$videoPath = if (!$MotionOnly -or (Test-Path -LiteralPath $Video)) { (Resolve-Path -LiteralPath $Video).Path }
if ($videoPath -and (Get-FileHash -LiteralPath $videoPath -Algorithm SHA256).Hash -ne '1B5630F5CA6BBA2168E9DF7F17DF9902F38F47241E5686A9BB813BF629B305AE') {
    Write-Warning 'The motion masks and timing in this project are specific to the original file.'
}
function Assert-InkVideo {
    if ($LASTEXITCODE -ne 0) { throw "Video processing failed with exit code $LASTEXITCODE" }
}
Push-Location -LiteralPath (Split-Path $PSScriptRoot -Parent)
$prevUtf8 = $env:PYTHONUTF8
$prevFfmpeg = $env:FFMPEG
try {
    $env:PYTHONUTF8 = '1'
    $ff = Get-ChildItem -LiteralPath 'work\bin\py' -Filter 'ffmpeg*.exe' -File -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($ff) { $env:FFMPEG = $ff.FullName }
    if (!$env:FFMPEG) { $env:FFMPEG = (Get-Command ffmpeg.exe).Source }
    if ($MotionOnly) {
        New-Item -ItemType Directory -Path work -Force | Out-Null
        python '制作文件\03_export.py' move
        Assert-InkVideo
    } else {
        $sr = 'work\bin\realesr\realesrgan-ncnn-vulkan.exe'
        if (!(Test-Path -LiteralPath $sr)) { throw 'See the Real-ESRGAN link in the guide and extract the Windows package into work\bin\realesr.' }
        python -c "import cv2, numpy"
        Assert-InkVideo
        python '制作文件\01_loop.py' $videoPath
        Assert-InkVideo
        New-Item -ItemType Directory -Path 'work\up' -Force | Out-Null
        & $sr -i work/loop -o work/up -n realesrgan-x4plus -s 4 -t 384 -f png -j 1:1:2
        Assert-InkVideo
        python '制作文件\02_master.py'
        Assert-InkVideo
        python '制作文件\03_export.py'
        Assert-InkVideo
    }
    if ($videoPath) { python '制作文件\04_check.py' $videoPath }
    else { python '制作文件\04_check.py' }
    Assert-InkVideo
    $first = (Get-ChildItem -Path '成品\01_*.mp4' | Select-Object -First 1).FullName
    & $env:FFMPEG -v error -y -i $first -vf 'scale=540:1188:flags=lanczos:in_color_matrix=bt709:out_color_matrix=bt709,format=yuv420p' `
        -an -c:v libx264 -preset medium -crf 16 -colorspace bt709 -color_trc bt709 -color_primaries bt709 -color_range tv `
        -bsf:v 'h264_metadata=colour_primaries=1:transfer_characteristics=1:matrix_coefficients=1:video_full_range_flag=0' -movflags +faststart+write_colr 'work/preview-cycle.mp4'
    Assert-InkVideo
    & $env:FFMPEG -v error -y -stream_loop 1 -i 'work/preview-cycle.mp4' -an -c:v copy -movflags +faststart+write_colr '连续两轮预览.mp4'
    Assert-InkVideo
} finally {
    $env:PYTHONUTF8=$prevUtf8
    $env:FFMPEG=$prevFfmpeg
    Pop-Location
}

"""H.264 exports, full-frame plus the Find X8 Ultra framing and parallax pass."""
import cv2 as cv,numpy as np
import subprocess, sys, os
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
os.chdir(ROOT)
D=Path("成品")
B=Path("work")
D.mkdir(exist_ok=True)
cv.setNumThreads(5)
ff=str(os.getenv('FFMPEG') or next((B/'bin/py').rglob('ffmpeg*.exe'),'ffmpeg'))
def get(i):return np.load(B/'masters'/f'{(i+64)%72:03}.npy')
def save(path,f,params=[]):
    ok,img=cv.imencode(path.suffix,f,params)
    assert ok
    path.write_bytes(img.tobytes())
def encode(filename,wh,n,frame,crf,cap,level,extras=[]):
    w,h=wh
    cmd=[ff,'-nostdin','-v','error','-y','-f','rawvideo','-pix_fmt','bgr24','-s:v',f'{w}x{h}','-framerate','24','-i','pipe:0','-map','0:v:0','-an','-sn','-dn',
        '-vf','scale=iw:ih:out_color_matrix=bt709:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p,setsar=1',
        '-c:v','libx264','-preset','slow','-threads','10','-profile:v','high','-level:v',level,
        '-crf',str(crf),'-maxrate',str(cap)+'M','-bufsize',str(cap*2)+'M',
        '-x264-params','keyint=144:min-keyint=144:scenecut=0:open-gop=0:ref=4:aq-mode=3:aq-strength=0.82:ipratio=1.6:deblock=-1,-1',
        '-bsf:v','h264_metadata=colour_primaries=1:transfer_characteristics=1:matrix_coefficients=1:video_full_range_flag=0',
        '-colorspace','bt709','-color_trc','bt709','-color_primaries','bt709','-color_range','tv','-movflags','+faststart+write_colr','-video_track_timescale','24000',*extras,str(D/filename)]
    p=subprocess.Popen(cmd,stdin=subprocess.PIPE)
    try:
        for i in range(n):
            z=frame(i)
            assert z.shape==(h,w,3) and z.dtype==np.uint8
            p.stdin.write(z.tobytes())
            if i%24==0:print(filename,i,'/',n,flush=True)
    finally:
        p.stdin.close()
        code=p.wait()
    assert code==0
    # Keep the container and the AVC stream's color tags consistent, including
    # FFmpeg builds that rewrite primaries during RGB conversion.
    tmp=B/'tagged.mp4'
    flags=['-use_editlist','0'] if filename.startswith('02') else []
    subprocess.run([ff,'-nostdin','-y','-v','error','-i',str(D/filename),'-an','-c:v','copy',
        '-bsf:v','h264_metadata=colour_primaries=1:transfer_characteristics=1:matrix_coefficients=1:video_full_range_flag=0',
        '-colorspace','bt709','-color_primaries','bt709','-color_trc','bt709','-color_range','tv',
        '-movflags','+faststart+write_colr','-video_track_timescale','24000',*flags,str(tmp)],check=True)
    tmp.replace(D/filename)
    print('OK',filename,(D/filename).stat().st_size,flush=True)
# 1746 x 3840 to 1440 x 3168. Retain a little extra space for the right waterfall.
L=231
W=1746
W0,H0=1440,3168
def crop(z):
    return cv.resize(z[:,L:L+W],(W0,H0),interpolation=cv.INTER_AREA)
def phone(i):return crop(get(i))
def assets():
    save(D/'05_锁屏静帧_1440x3168.jpg',phone(0),[cv.IMWRITE_JPEG_QUALITY,98])
    save(B/'still.jpg',cv.resize(phone(0),(540,1188),interpolation=cv.INTER_AREA),[cv.IMWRITE_JPEG_QUALITY,95])
    save(B/'thumb.jpg',cv.resize(phone(0),(270,594),interpolation=cv.INTER_AREA),[cv.IMWRITE_JPEG_QUALITY,92])
    save(B/'icon.png',cv.resize(get(0)[2160:2880,260:980],(192,192),interpolation=cv.INTER_AREA))
    (B/'tests').mkdir(exist_ok=True)
    save(B/'tests/preview.png',cv.resize(phone(0),(540,1188),interpolation=cv.INTER_AREA))
def move():
    import parallax
    # Only the existing 03 is decoded. No upscaler or intermediate masters needed.
    source=next(D.glob('03_*.mp4'))
    stream=parallax.frames(ff,source,144)
    first=next(stream)
    parallax.prepare(first,crop,save)
    compose=parallax.renderer()
    def render(i):
        a=2*np.pi*(i+18)/144.
        return compose(crop(first if i==0 else next(stream)),np.cos(a),np.sin(a))
    encode('01_FindX8Ultra_景深循环_6s.mp4',(1440,3168),144,render,13,36,'5.1')
    assert next(stream,None) is None
if __name__=='__main__':
    mode=sys.argv[1] if len(sys.argv)>1 else 'all'
    if mode in ['all','static']:
        assets()
        encode('02_FindX8Ultra_定机位循环_3s.mp4',(1440,3168),72,phone,11,36,'5.1',['-bf','0','-use_editlist','0'])
    if mode in ['all','4k']:
        encode('03_水墨剑客_4K_2160x3840.mp4',(2160,3840),72,get,10,60,'5.1')
    if mode in ['all','move']:move()
    if mode in ['all','compat']:
        encode('04_兼容版_1080x1920.mp4',(1080,1920),72,lambda i:cv.resize(get(i+22-64),(1080,1920),interpolation=cv.INTER_AREA),-1,8,'4.1',['-qp','12','-x264-params','keyint=144:scenecut=0:open-gop=0:ref=4:ipratio=1.95'])

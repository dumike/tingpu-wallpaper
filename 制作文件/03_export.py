"""H.264 exports, full-frame plus the Find X8 Ultra framing and parallax pass."""
import cv2 as cv,numpy as np
import subprocess, sys, os
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
os.chdir(ROOT)
D=Path("成品")
F=Path("制作文件")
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
def smooth(v):
    x=np.clip(v,0,1)
    return x*x*(3-2*x)
Y,X=np.mgrid[:1280,:720].astype(np.float32)
def shape(path,sig):
    m=np.zeros_like(X)
    cv.fillPoly(m,[np.int32(path)],1.)
    return cv.GaussianBlur(m,(0,0),sig,borderType=cv.BORDER_REPLICATE)
def make_depth():
    # Paint depth in source coordinates. Give rigid edges and the entire path
    # of the cloak a plateau, with deformation confined to soft mist.
    d=.025+.11*smooth((Y-55.)/380.)+.18*smooth((Y-363.)/530.)
    def paint(value,path,sig):
        nonlocal d
        m=shape(path,sig)
        d=d+(value-d)*m
    paint(.225,[(724,-10),(568,-10),(531,103),(418,139),(363,220),(380,319),(233,300),(144,520),(720,750)],24)
    paint(.332,[(319,301),(404,316),(447,405),(555,549),(304,678),(223,589),(229,414)],16)
    paint(.41,[(0,412),(117,503),(224,570),(221,676),(120,771),(-1,787)],24)
    paint(.55,[(340,547),(583,535),(634,501),(720,427),(721,1027),(490,1069),(354,956),(283,791),(308,676)],16)
    paint(.675,[(602,667),(720,616),(720,1056),(560,1095),(489,962),(534,812)],23)
    d+=smooth((Y-981.)/218.)*(.82-d)
    near=shape([(-5,541),(116,596),(193,629),(252,707),(292,739),(318,867),(352,915),(396,982),(455,1138),(254,1240),(224,1280),(-5,1280)],15)
    d=d*(1.-near)+near
    # Hold the sword, pine and temple still within their respective planes.
    d=np.maximum(d,shape([(154,731),(283,733),(315,908),(152,948)],7))
    return d
baseDepth=make_depth()
# 1746 x 3840 to 1440 x 3168. Retain a little extra space for the right waterfall.
L=231
W=1746
W0,H0=1440,3168
def crop(z):
    return cv.resize(z[:,L:L+W],(W0,H0),interpolation=cv.INTER_AREA)
def phone(i):return crop(get(i))
def depth_map():
    return crop(cv.resize(baseDepth,(2160,3840),interpolation=cv.INTER_CUBIC)).clip(0,1)
def assets():
    m=depth_map()
    save(F/'FindX8Ultra_depth.png',np.rint(m*255).astype('uint8'))
    save(F/'depth_source.png',np.rint(baseDepth*255).astype('uint8'))
    save(B/'depth.png',np.rint(cv.resize(m,(540,1188),interpolation=cv.INTER_AREA)*255).astype('uint8'))
    save(D/'05_锁屏静帧_1440x3168.jpg',phone(0),[cv.IMWRITE_JPEG_QUALITY,98])
    save(B/'still.jpg',cv.resize(phone(0),(540,1188),interpolation=cv.INTER_AREA),[cv.IMWRITE_JPEG_QUALITY,95])
    save(B/'thumb.jpg',cv.resize(phone(0),(270,594),interpolation=cv.INTER_AREA),[cv.IMWRITE_JPEG_QUALITY,92])
    save(B/'icon.png',cv.resize(get(0)[2160:2880,260:980],(192,192),interpolation=cv.INTER_AREA))
    save(B/'tests/preview.png',cv.resize(phone(0),(540,1188),interpolation=cv.INTER_AREA))
def move():
    d=depth_map()
    yy,xx=np.mgrid[:H0,:W0].astype(np.float32)
    # Leave the top margin for the clock. One complete orbit per two fabric cycles.
    # Use camera motion across the full frame, without reflecting any image edges.
    xp=(xx+.5-W0/2)*(W/W0)*.988+L+W/2-.5
    yp=(yy+.5-H0/2)*(3840/H0)*.988+1920-.5
    def render(i):
        a=2*np.pi*i/144.+np.pi*.5
        u=xp+(d-.30)*float(26.*np.sin(a))
        v=yp+(d-.30)*float(10.*np.cos(a))
        assert u.min()>=2 and u.max()<=2157 and v.min()>=2 and v.max()<=3837
        return cv.remap(get(i),u,v,cv.INTER_CUBIC)
    encode('01_FindX8Ultra_景深循环_6s.mp4',(1440,3168),144,render,13,26,'5.1')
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

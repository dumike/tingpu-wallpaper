"""Make a forward-playing, 72-frame video texture from this 96-frame portrait clip."""
from pathlib import Path
import cv2 as cv, numpy as np
from functools import lru_cache
import subprocess,sys,os

ROOT=Path(__file__).resolve().parents[1]
os.chdir(ROOT)
W=Path("work")
F=W/"frames"
O=W/"loop"
O.mkdir(exist_ok=True,parents=True)
if len(sys.argv)>1 or len(list(F.glob('*.png')))!=96:
    F.mkdir(exist_ok=True,parents=True)
    ff=os.getenv('FFMPEG') or next((W/'bin/py').rglob('ffmpeg*.exe'),'ffmpeg')
    subprocess.run([str(ff),'-v','error','-y','-i',sys.argv[1],'-an','-fps_mode','passthrough','-start_number','0','-compression_level','2',str(F/'%03d.png')],check=True)
cv.setNumThreads(4)
frames=np.array([cv.imread(str(F/f'{i:03}.png')) for i in range(96)])
assert frames.shape==(96,1280,720,3)
Y,X=np.indices((1280,720),dtype=np.float32)
def smooth(v):
    s=np.clip(v,0,1)
    return s*s*(3.-2.*s)
def poly(points,k):
    a=np.zeros((1280,720),np.float32)
    cv.fillPoly(a,[np.array(points,np.int32)],1)
    return cv.GaussianBlur(a,(0,0),k)
def diag(x,y,w,h,k=6):
    return poly([(x,y),(x+w,y),(x+w,y+h),(x,y+h)],k)
def u8(f): return cv.convertScaleAbs(np.maximum(f,0))
def blend(a,b,weight):
    if isinstance(weight,np.ndarray) and weight.ndim==2 and a.ndim==3:weight=weight[...,None]
    return (1.-weight)*a+weight*b

# Overlap the waterfalls with transitions travelling in the direction of flow.
water=np.maximum.reduce([poly([(529,318),(562,212),(668,186),(643,415),(626,514),(546,543)],9),
    poly([(260,314),(288,309),(261,466),(233,486)],5),diag(518,850,72,108,6),diag(154,580,70,103)])
water_center=6.+12.*np.clip((Y-210.)/320.,0.,1.)
water_center=np.where(Y>550,7.+9.*np.clip((Y-845)/124,0,1),water_center)
water_center+=1.65*np.sin(X*.079)
water_center=np.clip(water_center,5.5,17.5)
fog=poly([(231,643),(329,537),(355,445),(506,463),(564,518),(606,673),(473,705),(380,756),(263,737)],19)
# Use a steady reference for buildings, mountains, tree bark and other fixed details.
bg=np.median(frames[1::7],axis=0).astype(np.float32)
ref=cv.addWeighted(bg,.52,frames[35].astype('float32'),.48,0)
# Restore the temporal median along the trajectories of small falling leaves and birds.
leafs=np.maximum.reduce([diag(450,25,264,113),diag(28,315,74,61),diag(467,292,155,153),diag(478,459,124,138),
        diag(301,875,118,144),diag(373,963,310,172),diag(45,760,130,202)])
ref=blend(ref,bg,leafs)
pool=diag(299,1171,317,109,8)
pool[1264:]=pool[1263]
m=np.maximum.reduce([water,fog*.96,leafs,pool,diag(412,779,149,96,15),diag(380,950,140,100,14)])
# Keep fine dust and ripples, with partial suppression of background codec shimmer.
def background(k):
    a=frames[k].astype('float32')
    if k>=72:
        j=k-72
        wt=smooth((j-water_center)/10.+.5)
        cutoff=smooth((j-.5)/22.)
        q=blend(np.full_like(Y,cutoff),wt,water)
        q=blend(q,smooth((j-1.)/9.),pool)
        a=blend(a,frames[j],q)
    return blend(ref,a,m)

# The cloak completes its swing sooner than the water loop. Interpolate just this
# patch, aligning the two swinging edges with bidirectional optical flow.
x0,y0,x1,y1=98,734,320,951
sy,sx=np.mgrid[0:y1-y0,0:x1-x0].astype('float32')
grid=np.dstack((sx,sy))
def warp(im,f):
    return cv.remap(im,grid+f,None,cv.INTER_CUBIC,borderMode=cv.BORDER_REFLECT101)
def interp(l,r,u,wide=False):
    u=float(u)
    if u<1.e-5:return l
    if u>.99999:return r
    def gray(x):
        g=cv.cvtColor(x,cv.COLOR_BGR2GRAY)
        return cv.createCLAHE(clipLimit=1.4,tileGridSize=(5,5)).apply(g)
    a,b=gray(l),gray(r)
    def flow(a,b):
        return cv.calcOpticalFlowFarneback(a,b,None,.55,4,19 if wide else 13,7,7,1.4,cv.OPTFLOW_FARNEBACK_GAUSSIAN)
    f,g=flow(a,b),flow(b,a)
    fa=-u*f
    fb=-(1-u)*g
    for _ in range(3):
        fa=-u*cv.remap(f,grid+fa,None,cv.INTER_LINEAR,borderMode=cv.BORDER_REPLICATE)
        fb=-(1-u)*cv.remap(g,grid+fb,None,cv.INTER_LINEAR,borderMode=cv.BORDER_REPLICATE)
    p=warp(l,fa)
    q=warp(r,fb)
    # At an occlusion prefer one side. This retains a defined silhouette.
    d=np.abs(cv.cvtColor(p,cv.COLOR_BGR2GRAY).astype('float32')-cv.cvtColor(q,cv.COLOR_BGR2GRAY))
    h=cv.GaussianBlur(smooth((d-11)/54.),(0,0),1.15)
    return u8(blend(p,q,u+(smooth((u-.3)/.4)-u)*h))
@lru_cache(maxsize=80)
def cape(k):
    a=frames[k,y0:y1,x0:x1]
    if k<67:return a
    return interp(a,frames[k-60,y0:y1,x0:x1],smooth((k-67.)/12.),True)
cm=poly([(96,824),(160,781),(208,770),(229,746),(286,750),(301,832),(305,900),(271,937),(157,936),(100,899)],5)[y0:y1,x0:x1]
cm*=smooth(sx/16)*smooth((x1-x0-1-sx)/14)
for n in range(72):
    k=24+(n+12)%72
    a=background(k)
    t=19.+((n*5/6+17.)%60.)
    l=int(t)
    patch=interp(cape(l),cape(l+1 if l<78 else 19),t-l)
    a[y0:y1,x0:x1]=blend(a[y0:y1,x0:x1],patch,cm)
    assert cv.imwrite(str(O/f'{n:03}.png'),u8(a),[cv.IMWRITE_PNG_COMPRESSION,2])
print('72 frames at 24 fps')

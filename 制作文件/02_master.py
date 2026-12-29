"""Stabilize model detail in time, restore source color, and make a UHD master."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import cv2 as c, numpy as np, os
os.chdir(Path(__file__).resolve().parents[1])
W=Path('work')
M=W/'masters'
M.mkdir(parents=True,exist_ok=True)
c.setNumThreads(3)
S=(2160,3840)
# Choose a phase with an open cape and an ordinary step across the stream boundary.
phase=10
def name(i):return f'{(i+phase)%72:03}.png'
def read(i):
    low=c.imread(str(W/'loop'/name(i)))
    z=c.imread(str(W/'up'/name(i)))
    assert z.shape[:2]==(5120,2880)
    rgb=c.resize(z,S,interpolation=c.INTER_AREA)
    # Bring low-frequency tone and the original ink wash back into the restoration.
    delta=c.subtract(low,c.resize(rgb,(720,1280),interpolation=c.INTER_AREA),dtype=c.CV_32F)
    correction=c.resize(c.GaussianBlur(delta,(0,0),1.3),S,interpolation=c.INTER_LINEAR)
    c.addWeighted(rgb,1.,correction,.82,0.,rgb,dtype=c.CV_8U)
    return c.addWeighted(rgb,.845,c.resize(low,S,interpolation=c.INTER_CUBIC),.155,0.)
def smooth(x):
    t=np.clip(x,0.,1.)
    return t*t*(3.-2.*t)
# A motion mask with a locked background prevents temporal crawling on the pagoda
# and the far mountain range. Pool and waterfall keep their frame-level texture.
gray=np.stack([c.imread(str(W/'loop'/name(i)),0) for i in range(72)]).astype(np.float32)
motion=gray.std(0)
del gray
m=smooth((c.GaussianBlur(c.dilate(motion,np.ones((5,5),np.uint8)),(0,0),1.8)-.27)/1.75)
m=c.GaussianBlur(m,(0,0),1.4)
m=c.resize(m,S,interpolation=c.INTER_LINEAR)
anchor=read(0)
def out(i,prev,mid,nxt):
    mean=c.addWeighted(prev,.5,nxt,.5,0.)
    delta=c.cvtColor(c.absdiff(mid,mean),c.COLOR_BGR2GRAY)
    q=c.GaussianBlur(delta,(7,7),1.1)
    strength=np.maximum(0,.48-q.astype('float32')*.06)
    result=np.empty_like(mid)
    for j in range(3):
        a=mid[:,:,j].astype('float32')
        a+=(mean[:,:,j]-a)*strength
        b=anchor[:,:,j]
        result[:,:,j]=np.clip(np.rint(b+(a-b)*m),0,255).astype(np.uint8)
    np.save(M/f'{i:03}',result)
    if i%12==0:print('master',i,flush=True)
with ThreadPoolExecutor(3) as pool:
    a,b=read(71),anchor
    queue=[pool.submit(read,1),pool.submit(read,2)]
    pending=[]
    for i in range(72):
        nxt=queue.pop(0).result() if i<71 else anchor
        if i<69:queue.append(pool.submit(read,i+3))
        pending.append(pool.submit(out,i,a,b,nxt))
        if len(pending)>=3:pending.pop(0).result()
        a,b=b,nxt
    for job in pending:job.result()

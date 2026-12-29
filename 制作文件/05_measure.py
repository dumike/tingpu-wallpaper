from pathlib import Path
import cv2 as cv
import numpy as np
import json, sys

# Source coordinates of stationary features. Avoid animated cloth, fog and water.
LANDMARKS={'far':(362,144,33,24),'pavilion':(451,626,44,40),'sword':(246,788,27,30),'rock':(302,914,22,13)}


def fitpeak(row,i):
    left,center,right=map(float,row[i-1:i+2])
    return (right-left)/max(1.e-8,2*(2*center-left-right))


def compare(a,b,fit=.94):
    H,W=a.shape[:2]
    assert a.shape==b.shape
    out={}
    for name,(x,y,r,s) in LANDMARKS.items():
        x,y=round((.5+(x-368)/582/fit)*W),round((.5+(y-640)/1280/fit)*H)
        r,s=round(r*W/582),round(s*H/1280)
        dx,dy=round(W*.066),round(H*.041)
        boxes=[a[y-s:y+s,x-r:x+r],b[y-s-dy:y+s+dy,x-r-dx:x+r+dx]]
        img,search=[cv.cvtColor(p,cv.COLOR_BGR2GRAY) for p in boxes]
        score=cv.matchTemplate(search,img,cv.TM_CCOEFF_NORMED)
        _,peak,_,(u,v)=cv.minMaxLoc(score)
        assert peak>.90 and 0<u<2*dx and 0<v<2*dy,(name,peak,u,v)
        out[name]=[round(u+fitpeak(score[v],u)-dx,3),round(v+fitpeak(score[:,u],v)-dy,3),round(peak,5)]
    out['relative']=np.round(np.subtract(out['sword'][:2],out['far'][:2]),3).tolist()
    return out


def video(path,old):
    # Opposing orbit positions 72 frames apart have identical cloth motion.
    ids=[0,72,36,108] if old else [54,126,90,18]
    frames={}
    v=cv.VideoCapture(str(path))
    for i in range(144):
        ok,im=v.read()
        assert ok
        if i in ids:frames[i]=im
    v.release()
    table={}
    for j,axis in enumerate(('x','y')):
        pair=ids[2*j:2*j+2]
        result=compare(*[frames[i] for i in pair],fit=.988 if old else .94)
        result['frames']=pair
        result['one_side_px']=round(abs(result['relative'][j])/2,3)
        result['percent']=round(result['one_side_px']*100/[1440,3168][j],3)
        table[axis]=result
    return table


if __name__=='__main__':
    root=Path(__file__).resolve().parents[1]
    if len(sys.argv)>1:
        print('Previous 01',json.dumps(video(Path(sys.argv[1]),True),indent=2))
    current=video(next((root/'成品').glob('01_*.mp4')),False)
    print('Current 01',json.dumps(current,indent=2))
    assert 4.5<=current['x']['percent']<=5.5 and 2.5<=current['y']['percent']<=3.5
    for result in current.values():
        assert max(map(abs,result['pavilion'][:2]))<.5
        assert np.max(np.abs(np.subtract(result['sword'][:2],result['rock'][:2])))<1

    # The preview must contain two identical, independently decodable loops.
    cap=cv.VideoCapture(str(root/'连续两轮预览.mp4'))
    assert abs(cap.get(cv.CAP_PROP_FPS)-24)<.01
    times=[]
    loop=[]
    for i in range(288):
        ok,image=cap.read()
        assert ok and image.shape==(1188,540,3)
        times.append(cap.get(cv.CAP_PROP_POS_MSEC))
        gray=cv.cvtColor(image,cv.COLOR_BGR2GRAY)
        if i<144:loop.append(gray)
        else:assert np.array_equal(loop[i-144],gray)
    assert not cap.read()[0] and np.abs(np.diff(times)-1000/24).max()<.1
    cap.release()
    diff=np.array([cv.absdiff(frame,loop[i-1]).mean() for i,frame in enumerate(loop)])
    print('Preview: 288 frames, seam / median',diff[0]/np.median(diff[1:]))
    assert .04<diff.min() and diff[0]<np.median(diff[1:])*1.6

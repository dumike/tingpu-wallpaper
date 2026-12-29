from pathlib import Path
import cv2 as cv
import numpy as np
import json, sys

# Centers and half extents on the 720x1280 original. Track the visible left
# ridge separately from the pale peaks, and the rock beside the falling water.
LANDMARKS={
    'far':(205,299,24,22), 'peaks':(362,144,33,24),
    'waterfall_cliff':(501,278,29,40), 'upper':(357,352,37,17),
    'pavilion':(451,626,44,40), 'eave':(422,618,20,13),
    'pine':(605,548,21,20), 'wall':(390,735,32,30),
    'sword':(246,788,27,30), 'rock':(285,904,16,9)
}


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
        # The right pine's search window extends past the edge of the frame.
        x0,y0=max(0,x-r-dx),max(0,y-s-dy)
        boxes=[a[y-s:y+s,x-r:x+r],b[y0:y+s+dy,x0:x+r+dx]]
        img,search=[cv.cvtColor(p,cv.COLOR_BGR2GRAY) for p in boxes]
        score=cv.matchTemplate(search,img,cv.TM_CCOEFF_NORMED)
        _,peak,_,(u,v)=cv.minMaxLoc(score)
        assert peak>.90 and 0<u<score.shape[1]-1 and 0<v<score.shape[0]-1,(name,peak,u,v)
        out[name]=[round(x0+u+fitpeak(score[v],u)-(x-r),3),
                   round(y0+v+fitpeak(score[:,u],v)-(y-s),3),round(peak,5)]
    return out


def measure_pair(a,b,axis):
    matches=compare(a,b)
    j='xy'.index(axis)
    span=a.shape[1-j]
    px={k:round((v[j]-matches['pavilion'][j])/2,4) for k,v in matches.items()}
    return dict(matches=matches,one_side_px=px,
                percent={k:round(v*100/span,4) for k,v in px.items()})


def validate(table):
    for axis,result in table.items():
        raw,p=result['matches'],result['percent']
        for fixed in ('pavilion','eave','wall','pine'):
            assert max(map(abs,raw[fixed][:2]))<.5,(axis,fixed,raw[fixed])
        assert np.max(np.abs(np.subtract(raw['sword'][:2],raw['rock'][:2])))<1
        lo,hi,gap=(2.4,3.0,.4) if axis=='x' else (1.5,1.9,.25)
        for far in ('far','peaks'):
            assert lo<=-p[far]<=hi,(axis,far,p)
            steps=[p[far],p['waterfall_cliff'],p['upper'],p['pavilion']]
            assert np.min(np.diff(steps))>=gap,(axis,steps)
        assert p['sword']>0 and (axis!='x' or 2.8<=p['sword']<=3.2),p


def video(path):
    # Opposing orbit positions 72 frames apart have identical cloth motion.
    ids=[54,126,90,18]
    frames={}
    v=cv.VideoCapture(str(path))
    for i in range(144):
        ok,im=v.read()
        assert ok and im.shape==(3168,1440,3)
        if i in ids:frames[i]=im
    v.release()
    table={}
    for j,axis in enumerate(('x','y')):
        pair=ids[2*j:2*j+2]
        result=measure_pair(frames[pair[0]],frames[pair[1]],axis)
        result['frames']=pair
        table[axis]=result
    return table


if __name__=='__main__':
    root=Path(__file__).resolve().parents[1]
    if len(sys.argv)>1:
        print('Previous 01',json.dumps(video(Path(sys.argv[1])),indent=2))
    current=video(next((root/'成品').glob('01_*.mp4')))
    print('Current 01',json.dumps(current,indent=2))
    validate(current)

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

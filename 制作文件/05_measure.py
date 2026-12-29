from pathlib import Path
import cv2 as cv
import numpy as np
import json, sys

# Layer, center and half extents on the original 720x1280 grid.
# Use the lips of both falls for screenshots taken at different water phases.
LANDMARKS={
    'far':(0,205,299,24,22), 'peaks':(0,362,144,30,21),
    'waterfall_cliff':(0,501,278,29,40), 'main_falls':(0,599,212,20,12),
    'left_falls':(0,264,345,12,18),
    'upper':(1,357,352,32,17), 'upper_pine':(1,300,387,15,14),
    'peak_face':(1,315,475,23,33), 'peak_foot':(1,283,601,16,26),
    'pavilion':(2,451,626,44,40), 'eave':(2,422,618,20,13),
    'pine':(2,599,548,13,15), 'wall':(2,390,735,32,30),
    'lower_wall':(2,377,838,22,20),
    'sword':(3,246,788,23,23), 'rock':(3,300,913,23,15),
    'front_pine':(3,172,681,21,21)
}
LIMITS={'x':[(1.5,1.7),(3.1,3.4),(4.7,5.0)],
        'y':[(.7,.9),(1.4,1.6),(2.1,2.4)]}


def fitpeak(row,i):
    left,center,right=map(float,row[i-1:i+2])
    return (right-left)/max(1.e-8,2*(2*center-left-right))


def match(img,search,dx,dy):
    score=cv.matchTemplate(search,img,cv.TM_CCOEFF_NORMED)
    _,peak,_,(u,v)=cv.minMaxLoc(score)
    assert peak>.90 and 0<u<score.shape[1]-1 and 0<v<score.shape[0]-1,(peak,u,v)
    return [round(u+fitpeak(score[v],u)-dx,3),
            round(v+fitpeak(score[:,u],v)-dy,3),round(peak,5)]


def box(point,W,H,fit,axis=None):
    layer,x,y,r,s=point
    x,y=round((.5+(x-368)/582/fit)*W),round((.5+(y-640)/1280/fit)*H)
    # Center the template on the subject in the FIRST extreme. The search
    # in the second image covers both directions, including no motion.
    if axis=='x':x-=round(W*(.016*layer if fit==.90 else .03*(layer==3)))
    if axis=='y':y-=round(H*(.0075*layer if fit==.90 else .017*(layer==3)))
    return x,y,round(r*W/582),round(s*H/1280)


def compare(a,b,fit=.90,axis=None):
    H,W=a.shape[:2]
    assert a.shape==b.shape
    a,b=[cv.cvtColor(f,cv.COLOR_BGR2GRAY) for f in (a,b)]
    out={}
    for name,point in LANDMARKS.items():
        x,y,r,s=box(point,W,H,fit,axis)
        dx,dy=round(W*.112),round(H*.055)
        x0,y0=max(0,x-r-dx),max(0,y-s-dy)
        out[name]=match(a[y-s:y+s,x-r:x+r],b[y0:y+s+dy,x0:x+r+dx],x-r-x0,y-s-y0)
    return out


def measure_pair(a,b,axis,fit=.90):
    matches=compare(a,b,fit,axis)
    j='xy'.index(axis)
    span=a.shape[1-j]
    # Absolute screen coordinates: subtracting a drifting reference would
    # hide a camera pan. Only halve the travel between the two extremes.
    px={k:v[j]/2 for k,v in matches.items()}
    return dict(matches=matches,one_side_px=px,
                percent={k:round(v*100/span,4) for k,v in px.items()})


def validate(table):
    for axis,result in table.items():
        raw,p=result['matches'],result['percent']
        for name,(layer,*_) in LANDMARKS.items():
            if layer==0:
                assert max(map(abs,raw[name][:2]))<.5,(axis,name,raw[name])
            else:
                lo,hi=LIMITS[axis][layer-1]
                assert lo<=p[name]<=hi,(axis,name,p[name])
        assert 0<p['upper']<p['pavilion']<p['sword']
        for layer in (1,2,3):
            group=[raw[name][:2] for name,pt in LANDMARKS.items() if pt[0]==layer]
            assert np.max(np.ptp(group,axis=0))<1,(axis,layer,group)


def video(path,fit=.90):
    # Frames i and i+72 show the same water phase at opposite camera angles.
    ids=[54,126,90,18]
    frames={}
    fixed={k:v for k,v in LANDMARKS.items() if v[0]==0}
    fixed['main_water']=(0,607,341,16,22)
    fixed['left_water']=(0,260,385,10,20)
    tiles={name:[] for name in fixed}
    worst={name:0. for name in fixed}
    v=cv.VideoCapture(str(path))
    for i in range(144):
        ok,im=v.read()
        assert ok and im.shape==(3168,1440,3)
        if i in ids:frames[i]=im
        if fit==.90:
            for name,point in fixed.items():
                x,y,r,s=box(point,1440,3168,fit)
                tile=cv.cvtColor(im[y-s-5:y+s+5,x-r-5:x+r+5],cv.COLOR_BGR2GRAY)
                if i<72:
                    tiles[name].append(tile[5:-5,5:-5].copy())
                else:
                    dx,dy,_=match(tiles[name][i-72],tile,5,5)
                    worst[name]=max(worst[name],abs(dx),abs(dy))
                    assert worst[name]<.5,(name,i,dx,dy)
    v.release()
    table={}
    for j,axis in enumerate(('x','y')):
        pair=ids[2*j:2*j+2]
        result=measure_pair(frames[pair[0]],frames[pair[1]],axis,fit)
        result['frames']=pair
        table[axis]=result
    if fit==.90:print('72 phase pairs, maximum absolute drift (px)',worst)
    return table


if __name__=='__main__':
    root=Path(__file__).resolve().parents[1]
    if len(sys.argv)>1:
        print('Previous 01',json.dumps(video(Path(sys.argv[1]),fit=.94),indent=2))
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

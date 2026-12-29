"""Decoded frame statistics, in 8-bit luma. Measure all clips on a 1280-pixel tall grid."""
from pathlib import Path
import os,sys,cv2 as c,numpy as np,json
os.chdir(Path(__file__).resolve().parents[1])
def measure(path,reference=False):
    v=c.VideoCapture(str(path))
    assert v.isOpened()
    fps=v.get(c.CAP_PROP_FPS)
    assert abs(fps-24)<.01
    x,y=[int(v.get(k)) for k in [3,4]]
    width=round(x*1280/y)
    times=[]
    frames=[]
    while True:
        ok,fr=v.read()
        if not ok:break
        times.append(v.get(c.CAP_PROP_POS_MSEC))
        a=c.resize(fr,(width,1280),interpolation=c.INTER_AREA)
        frames.append(c.cvtColor(a,c.COLOR_BGR2GRAY))
    v.release()
    assert len(frames)==(96 if reference else (144 if path.name.startswith('01') else 72))
    assert np.abs(np.diff(times)-1000/24).max()<0.1
    changes=np.array([c.absdiff(k,frames[i-1]).mean() for i,k in enumerate(frames)])
    means=np.array([k.mean() for k in frames])
    if not reference:
        assert np.all(changes>.04) and means.min()>25 and np.max(changes)<np.median(changes)*2.6
        assert changes[0]<np.median(changes)*1.6
    label='source' if reference else path.name[:2]
    print(label,'steps',np.round(changes[:6],3),np.round(changes[-5:],3),'range',np.round([min(changes),max(changes)],3),'avg',round(changes.mean(),4),'seam/median',round(changes[0]/np.median(changes[1:]),3),flush=True)
    return {'clip':label,'width':x,'height':y,'fps':fps,'frames':len(frames),'seam':float(changes[0]),'median':float(np.median(changes[1:])),'max_inside':float(max(changes[1:])),'min_inside':float(min(changes[1:])),'seam_relative_to_median':float(changes[0]/np.median(changes[1:])),'mean_luma_range':[float(means.min()),float(means.max())]}
results=[]
if len(sys.argv)>1:results.append(measure(Path(sys.argv[1]),True))
for p in sorted(Path('成品').glob('*.mp4')):results.append(measure(p))
Path('制作文件/checks.json').write_text(json.dumps(results,indent=2),encoding='utf8')

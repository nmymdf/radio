from ev import *
from scipy.signal import butter,sosfilt
import sys
def hp(fc,o): 
    s=butter(o,fc/8000,'high',output='sos'); return lambda x: sosfilt(s,x)
F={'原樣':lambda x:x,'濾200':hp(200,4),'濾300':hp(300,4)}
def test(kw,enc,fn,name):
    k=spot(kw,enc); f=F[fn]; o=[]
    for nn,no,snr in (('安靜',None,0),('車噪5',CAR,5),('車噪0',CAR,0),('車噪-5',CAR,-5),('音樂5',MUS,5)):
        for p in ('xb','bb'):
            fs=sorted(glob.glob(f'w/{p}_*')); global rng
            import ev; ev.rng=np.random.default_rng(7)
            h=[hit(k,f(mix(rd(g),no,snr)))-{'ok'} for g in fs]; o.append(f"{nn}{p} {sum(map(bool,h))*100//len(fs)}")
    fa=[]
    for p in ('neg1','neg2','neg3','neg4','eneg'):
        fs=sorted(glob.glob(f'w/{p}_*')); fa.append(sum(bool(hit(k,f(mix(rd(g),CAR,5)))-{'ok'}) for g in fs))
    print(name,kw,enc[7:9],fn,' '.join(o),'誤醒',fa,flush=True)
for kw,enc,fn in (('mid','encoder.onnx','原樣'),('mid','encoder.onnx','濾200'),('mid','encoder.onnx','濾300'),('high','encoder.onnx','原樣'),('high','encoder.onnx','濾200'),('mid','encoder32.onnx','濾200')): test(kw,enc,fn,'')

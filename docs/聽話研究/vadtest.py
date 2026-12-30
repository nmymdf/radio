# 判斷「說完了沒」：把停頓放進句子裡，加上車噪、音樂，看有沒有在中間切斷、有沒有一直停不下來、有沒有被雜音騙
import numpy as np,glob,sherpa_onnx,time
src=open('ev.py').read().replace('/home/claude/ai-tablet/app/src/main/assets/kws/','/home/claude/radio/xiaobao-car/app/src/main/assets/kws/')
g={'__name__':'ev'}; exec(src,g); rd,CAR,MUS=g['rd'],g['CAR'],g['MUS']
def mk(th):
    c=sherpa_onnx.VadModelConfig(); c.silero_vad.model='silero_vad.onnx'; c.silero_vad.threshold=th; c.silero_vad.min_silence_duration=0.1; c.silero_vad.min_speech_duration=0.1; c.sample_rate=16000; c.num_threads=1
    return sherpa_onnx.VadModel.create(c)
rms=lambda x:float(np.sqrt((x**2).mean()))
fs=sorted(f for p in ('neg1','neg2','neg3','neg4') for f in glob.glob(f'w/{p}_*'))
rng=np.random.default_rng(5)
def turns(x,vad,END=15,ON=2):
    vad.reset(); W=512; sp=[]
    buf=np.zeros(0,np.float32); act=False; out=[]; q=0; r=0; st=0
    for i in range(0,len(x)-1600,1600):
        buf=np.concatenate([buf,x[i:i+1600].astype(np.float32)]); s=0;m=0
        while len(buf)>=W: s+=bool(vad.is_speech(buf[:W])); m+=1; buf=buf[W:]
        v=s*2>=m
        if not act:
            r=r+1 if v else max(0,r-1)
            if r>=ON: act=True; st=i/16000-.6; q=0
        else:
            q=0 if v else q+1
            if q>=END: out.append((st,i/16000)); act=False; r=0
    if act: out.append((st,99))
    return out
def one(noise,snr,gap,lv,th):
    v=mk(th); ok=split=nev=miss=ghost=0; lat=[]; N=40
    for j in range(N):
        a,b=rd(fs[rng.integers(len(fs))]),rd(fs[rng.integers(len(fs))]); a=a/np.abs(a).max(); b=b/np.abs(b).max()
        s=np.concatenate([a,np.zeros(int(gap*16000)),b]) if gap else a
        e=np.abs(s)>.05; s=s/rms(s[e])*lv
        x=np.concatenate([np.zeros(48000),s,np.zeros(80000)])
        if noise is not None:
            k=rng.integers(0,len(noise)-len(x)); n=noise[k:k+len(x)]; x=x+n/rms(n)*lv/10**(snr/20)
        x=np.clip(x,-1,1); t=turns(x,v); end=3+np.nonzero(e)[0][-1]/16000; beg=3+np.nonzero(e)[0][0]/16000
        hit=[q for q in t if q[0]<end and q[1]>beg]; ghost+=len(t)-len(hit)
        if not hit: miss+=1
        elif len(hit)>1: split+=1
        else: ok+=1
        if hit:
            if hit[-1][1]==99: nev+=1
            else: lat.append(hit[-1][1]-end)
            if hit[0][0]>beg+.05: miss+=0.0
    return f'完整 {ok}/{N} 切斷 {split} 沒聽到 {miss} 停不下來 {nev} 雜音騙到 {ghost} 等待 {np.mean(lat) if lat else 0:.1f}s'
t0=time.time()
for th in (0.5,0.3):
  for nm,no,snr in (('安靜',None,0),('車噪10',CAR,10),('車噪5',CAR,5),('車噪0',CAR,0),('音樂5',MUS,5)):
    for gap,lv in ((0,.05),(1.0,.05),(1.0,.008)):
        print('門檻',th,nm,'停頓',gap,'大小',lv,one(no,snr,gap,lv,th),flush=True)
v=mk(.5); print('純車噪 400 秒',len(turns(CAR[:6400000]*.1/rms(CAR),v)),'次；純音樂',len(turns(MUS[:6400000]*.1/rms(MUS),v)))
x=CAR[:1600000].astype(np.float32); t=time.process_time()
for i in range(0,len(x)-512,512): v.is_speech(x[i:i+512])
print('CPU %.2f%%'%((time.process_time()-t)))

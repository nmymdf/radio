import sherpa_onnx as s, numpy as np, wave, glob, sys, time
K='/home/claude/ai-tablet/app/src/main/assets/kws/'
rng=np.random.default_rng(1)
def rd(f):
    w=wave.open(f); return np.frombuffer(w.readframes(w.getnframes()),'<i2')/32768.
def spot(kw,enc='encoder.onnx'): return s.KeywordSpotter(tokens=K+'tokens.txt',encoder=K+enc,decoder=K+'decoder.onnx',joiner=K+'joiner.onnx',num_threads=1,max_active_paths=10,keywords_file=K+kw+'.txt',provider='cpu')
N=16000*400
from scipy.signal import butter,lfilter
def car(n): b,a=butter(1,180/8000); x=lfilter(b,a,rng.standard_normal(n)); return x/x.std()+.05*rng.standard_normal(n)
CAR=car(N)
def music(n):
    t=np.arange(n)/16000; y=np.zeros(n); L=8000
    for i in range(0,n-L,L):
        r=[130.8,146.8,164.8,196,220][rng.integers(5)]; tt=t[:L]; env=np.exp(-tt*3)
        for m,g in ((1,1),(1.25,.7),(1.5,.7),(2,.8),(3,.4),(4,.3)): y[i:i+L]+=g*env*np.sin(2*np.pi*r*m*tt)
        k=1600; y[i:i+k]+=1.5*np.exp(-tt[:k]*25)*rng.standard_normal(k)
    return y/y.std()
MUS=music(N)
sp=[rd(f) for f in sorted(glob.glob('w/neg*'))[::3]]; B=np.concatenate(sp); BAB=np.resize(B,N)+np.resize(np.roll(B,50000),N); BAB/=BAB.std()
def hit(k,x):
    st=k.create_stream(); h=set()
    for i in range(0,len(x),1600):
        st.accept_waveform(16000,x[i:i+1600].astype('f4'))
        while k.is_ready(st):
            k.decode_stream(st); r=k.get_result(st)
            if r: h.add(r); k.reset_stream(st)
    return h
def mix(v,noise,snr):
    x=np.concatenate([np.zeros(16000),v,np.zeros(12800)])
    if noise is None: return x
    o=rng.integers(0,N-len(x)); p=v[np.abs(v)>.02].std(); return np.clip(x+noise[o:o+len(x)]*p/10**(snr/20),-1,1)
if __name__=='__main__':
    for kw in sys.argv[1].split(','):
        k=spot(kw)
        for name,no,snr in (('安靜',None,0),('車噪15',CAR,15),('車噪5',CAR,5),('車噪0',CAR,0),('音樂15',MUS,15),('音樂5',MUS,5),('音樂0',MUS,0),('人聲10',BAB,10)):
            o=[]
            for p in ('xb','bb'):
                fs=sorted(glob.glob(f'w/{p}_*')); h=[hit(k,mix(rd(f),no,snr))-{'ok'} for f in fs]
                o.append(f"{p} {sum(bool(q) for q in h)*100//len(fs)}%"+(f"(認成另一個 {sum(bool(q) and not (('BoBo' in q)==(p=='bb')) for q in h)})"))
            print(kw,name,*o,flush=True)
        f=0;n=0
        for p in ('neg1','neg2','neg3','neg4','eneg'):
            fs=sorted(glob.glob(f'w/{p}_*')); c=[hit(k,mix(rd(g),CAR,15))-{'ok'} for g in fs]; print('  誤醒',p,sum(map(bool,c)),'/',len(fs))
        t=time.time(); print('  純音樂 400 秒',hit(k,MUS*.1),'兩人講話 400 秒',hit(k,BAB*.1),f'速度 {(time.time()-t)/800*100:.0f}%')

import re
s=open('vadtest.py').read(); s=s[:s.index('t0=time.time()')]; exec(s)
def det(th):
    c=sherpa_onnx.VadModelConfig(); c.silero_vad.model='silero_vad.onnx'; c.silero_vad.threshold=th; c.silero_vad.min_silence_duration=0.1; c.silero_vad.min_speech_duration=0.1; c.silero_vad.max_speech_duration=60; c.sample_rate=16000; c.num_threads=1
    return sherpa_onnx.VoiceActivityDetector(c,buffer_size_in_seconds=60)
P={}
class V2:
    def __init__(s,hi,lo): s.a=det(hi); s.b=det(lo)
    def reset(s): s.a.reset(); s.b.reset()
def turns(x,v,END=15,ON=2):
    v.reset(); act=False; out=[]; q=r=0; st=0; pk=0; fl=None
    for i in range(0,len(x)-1600,1600):
        f=x[i:i+1600].astype(np.float32); l=rms(f); pk=max(l,pk*0.98); g=min(max(.05/max(pk,1e-6),1),P['G'])
        f=np.clip(f*g,-1,1)
        for d in (v.a,v.b):
            d.accept_waveform(f)
            while not d.empty(): d.pop()
        hi=v.a.is_speech_detected(); lo=v.b.is_speech_detected()
        if not act:
            r=r+1 if hi else max(0,r-1)
            if r>=ON: act=True; st=i/16000-.6; q=0
        else:
            q=0 if lo else q+1
            if q>=END: out.append((st,i/16000)); act=False; r=0
    if act: out.append((st,99))
    return out
mk=lambda th: V2(P['hi'],P['lo'])
for hi,lo,G in ((.5,.35,8),(.4,.3,8),(.5,.5,8),(.5,.35,16)):
    P.update(hi=hi,lo=lo,G=G); print('==',hi,lo,G)
    for nm,no,snr,gap,lv in (('安靜小聲',None,0,1.0,.008),('安靜很小聲',None,0,1.0,.003),('車噪10',CAR,10,1.0,.05),('車噪10小聲',CAR,10,1.0,.008),('車噪5小聲',CAR,5,1.0,.008),('車噪5',CAR,5,1.0,.05),('車噪0',CAR,0,1.0,.05),('音樂5',MUS,5,0,.05)):
        print(' ',nm,one(no,snr,gap,lv,0),flush=True)
    for a in (.1,.01,.003): print('   純車噪300秒',a,len(turns(CAR[:4800000]*a/rms(CAR),mk(0))),'純音樂',len(turns(MUS[:1600000]*a/rms(MUS),mk(0))),end='')
    print()

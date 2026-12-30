s=open('vad2.py').read(); s=s[:s.index('for hi,lo,G in')]; exec(s)
def turns(x,v,END=None,ON=2):
    END=P['END']; v.reset(); act=False; out=[]; q=r=0; st=0; pk=0; fl=None
    for i in range(0,len(x)-1600,1600):
        f=x[i:i+1600].astype(np.float32); l=rms(f); pk=max(l,pk*0.98); g=min(max(.05/max(pk,1e-6),1),12)
        fl=l if fl is None else (fl*.7+l*.3 if l<fl else fl*(1.004 if act else 1.02)+0)
        f=np.clip(f*g,-1,1)
        for d in (v.a,v.b):
            d.accept_waveform(f)
            while not d.empty(): d.pop()
        hi=v.a.is_speech_detected(); lo=v.b.is_speech_detected()
        if not act:
            r=r+1 if hi else max(0,r-1)
            if r>=ON: act=True; st=i/16000-.6; q=0
        else:
            q=(q+P['W'] if l<=fl*P['K'] else 0) if lo else q+1
            if q>=END or act and (i/16000-st)>40: out.append((st,i/16000)); act=False; r=0; v.reset() if P['RS'] else None
    if act: out.append((st,99))
    return out
P.update(hi=.5,lo=.35,G=12,RS=True)
for K,END,W in ((1.25,15,.5),(1.25,15,.7),(1.15,14,.6)):
    P.update(K=K,END=END,W=W); print('==',K,END,W)
    for nm,no,snr,gap,lv in (('安靜',None,0,1.0,.05),('安靜小聲',None,0,1.0,.008),('安靜很小聲',None,0,1.0,.003),('車噪15',CAR,15,1.0,.05),('車噪10',CAR,10,1.0,.05),('車噪10小聲',CAR,10,1.0,.008),('車噪5',CAR,5,1.0,.05),('車噪0',CAR,0,1.0,.05),('音樂5',MUS,5,0,.05)):
        print(' ',nm,one(no,snr,gap,lv,0),flush=True)
    print('   純車噪300秒',len(turns(CAR[:4800000]*.1/rms(CAR),mk(0))),'純音樂',len(turns(MUS[:1600000]*.1/rms(MUS),mk(0))))

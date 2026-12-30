import numpy as np,glob
src=open('/home/claude/kws/ev.py').read().replace('/home/claude/ai-tablet/app/src/main/assets/kws/','/home/claude/radio/xiaobao-car/app/src/main/assets/kws/')
g={'__name__':'ev'}; exec(src,g)
rd,CAR=g['rd'],g['CAR']
rng=np.random.default_rng(3)
fs=sorted(f for p in ('neg1','neg2','neg3','neg4') for f in glob.glob(f'w/{p}_*'))
def rms(x): return np.sqrt((x**2).mean())
def run(snr,small,level,jit):
    cut=tot=0; brk=0; dead=0; n_s=0
    for f in fs:
        s=rd(f).astype(float); s=s[:len(s)//1600*1600]; e=np.array([rms(s[i:i+1600]) for i in range(0,len(s),1600)]); act=e>e.max()*0.1
        if act.sum()<8: continue
        s=s/np.sqrt((s[np.repeat(act,1600)]**2).mean())*level        # 說話的平均大小
        pad=np.zeros(16000*4); x=np.concatenate([pad,s,pad]); a=np.concatenate([np.zeros(40,bool),act,np.zeros(40,bool)])
        k=rng.integers(0,len(CAR)-len(x)) if len(CAR)>len(x) else 0
        n=np.resize(CAR[k:],len(x)).astype(float); n=n/rms(n)*level/10**(snr/20)
        # 路面和油門讓噪音忽大忽小
        t=np.arange(len(x))/16000; n*=10**(jit*np.sin(2*np.pi*t/6+rng.uniform(0,6))/20)
        y=x+n; L=[rms(y[i:i+1600]) for i in range(0,len(y),1600)]
        fl=0; op=0; out=[]
        for i,l in enumerate(L):
            fl=(l if i==0 else min(fl,l)) if i<3 else (fl*.8+l*.2 if l<fl else fl*.995+l*.005); fl=min(max(fl,5),4000)
            if l>(fl*1.7+45 if small else fl*1.5+35): op=max(op,10)
            elif op>0: op-=1
            out.append(op>0)
        o=np.array(out)
        # 晚三格送出：前面三格補得回來
        o2=o|np.roll(o,-1)|np.roll(o,-2)|np.roll(o,-3)
        c=(a&~o2).sum(); cut+=c; tot+=a.sum(); n_s+=1; brk+=c>=2; dead+=c>=a.sum()*.5
    return f"切掉 {cut/tot*100:4.0f}% 的說話聲，{brk/n_s*100:3.0f}% 的句子少了字，{dead/n_s*100:3.0f}% 少一半以上"
for small in (True,False):
  for level in (1500,400):
    for snr in (15,10,5): print('小車' if small else '大車','說話大小',level,'比噪音大',snr,'dB:',run(snr,small,level,3))

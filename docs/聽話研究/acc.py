import re,sys
src=open('/home/claude/kws/ev.py').read().replace('/home/claude/ai-tablet/app/src/main/assets/kws/','/home/claude/radio/xiaobao-car/app/src/main/assets/kws/')
g={'__name__':'ev'}; exec(src,g)
import numpy as np,glob
for mp in (10,4,2):
    g['spot'].__globals__['s']
    exec(src[src.index('def spot'):src.index('\n',src.index('def spot'))].replace('max_active_paths=10','max_active_paths=%d'%mp),g)
    k=g['spot']('high'); o=[]
    for name,no,snr in (('安靜',None,0),('車噪5',g['CAR'],5),('車噪0',g['CAR'],0),('音樂5',g['MUS'],5)):
        g['rng']=np.random.default_rng(7)
        for p in ('xb','bb'):
            fs=sorted(glob.glob(f'w/{p}_*')); o.append(f"{name}{p} {sum(bool(g['hit'](k,g['mix'](g['rd'](f),no,snr))-{'ok'}) for f in fs)}/{len(fs)}")
    fa=0
    for p in ('neg1','neg2','neg3','neg4','eneg'):
        for f in glob.glob(f'w/{p}_*'): fa+=bool(g['hit'](k,g['mix'](g['rd'](f),g['CAR'],15))-{'ok'})
    print('路徑',mp,*o,'誤醒',fa,flush=True)

import sherpa_onnx as s, numpy as np, wave, os
from scipy.signal import resample_poly
os.makedirs('w',exist_ok=True)
def save(n,a,sr):
    from math import gcd
    g=gcd(16000,sr); a=resample_poly(np.array(a),16000//g,sr//g); a=a/max(1e-6,np.abs(a).max())*.5
    with wave.open('w/'+n+'.wav','wb') as f: f.setnchannels(1);f.setsampwidth(2);f.setframerate(16000);f.writeframes((a*32767).astype('<i2').tobytes())
d='vits-icefall-zh-aishell3/'
z=s.OfflineTts(s.OfflineTtsConfig(model=s.OfflineTtsModelConfig(vits=s.OfflineTtsVitsModelConfig(model=d+'model.onnx',lexicon=d+'lexicon.txt',tokens=d+'tokens.txt'),num_threads=2),rule_fsts=''))
zt={'xb':'小宝小宝','neg1':'今天晚上我们去哪里吃饭比较好','neg2':'宝宝小心一点不要跑那么快','neg3':'前方五百米右转进入北新路','neg4':'这个小包包多少钱可以便宜一点吗'}
for k in range(0,174,6):
    for n,t in zt.items(): a=z.generate(t,sid=k,speed=1.0+.1*(k%3)); save(f'{n}_{k}',a.samples,a.sample_rate)
d='vits-piper-en_US-libritts_r-medium/'
e=s.OfflineTts(s.OfflineTtsConfig(model=s.OfflineTtsModelConfig(vits=s.OfflineTtsVitsModelConfig(model=d+'en_US-libritts_r-medium.onnx',tokens=d+'tokens.txt',data_dir=d+'espeak-ng-data'),num_threads=2)))
for k in range(0,900,31):
    for n,t in {'bb':'Hi, Bobo!','eneg':'I would like to go home before the shop closes tonight.'}.items(): a=e.generate(t,sid=k); save(f'{n}_{k}',a.samples,a.sample_rate)

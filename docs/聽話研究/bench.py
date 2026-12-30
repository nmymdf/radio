import sherpa_onnx,time,glob,numpy as np,wave,resource
A='/home/claude/radio/xiaobao-car/app/src/main/assets/kws/'
def rd(f):
    w=wave.open(f); return np.frombuffer(w.readframes(w.getnframes()),np.int16).astype(np.float32)/32768
x=rd('/home/claude/radio/tests/talk.wav')
for th in (1,2):
  for mp in (10,4,2,1):
    k=sherpa_onnx.KeywordSpotter(tokens=A+'tokens.txt',encoder=A+'encoder.onnx',decoder=A+'decoder.onnx',joiner=A+'joiner.onnx',num_threads=th,max_active_paths=mp,keywords_file=A+'high.txt',provider='cpu')
    s=k.create_stream(); c=time.process_time(); t=time.time()
    for i in range(0,len(x),1600):
        s.accept_waveform(16000,x[i:i+1600])
        while k.is_ready(s): k.decode_stream(s); r=k.get_result(s); 
    d=len(x)/16000; print('執行緒',th,'路徑',mp,'CPU %.1f%%'%((time.process_time()-c)/d*100),'牆鐘 %.1f%%'%((time.time()-t)/d*100),flush=True)

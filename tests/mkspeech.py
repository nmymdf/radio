"""做測試用的說話聲（起伏像說話的聲音，16000 Hz）。mkspeech.py 檔名 段落… 正數＝說幾秒，負數＝停幾秒。 作者：ArchieKUO"""
import math, struct, sys, wave
o = []; t = 0
for x in map(float, sys.argv[2:]):
    for i in range(int(abs(x) * 16000)):
        o.append(int(7000 * (0.65 + 0.35 * math.sin(t / 16000 * 25)) * math.sin(t / 16000 * 1400)) if x > 0 else 0); t += 1
w = wave.open(sys.argv[1], "wb"); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(struct.pack("<%dh" % len(o), *o)); w.close()

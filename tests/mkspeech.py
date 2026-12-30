"""做測試用的說話聲：從 talk.wav（合成的真人說話）一段一段接下去剪。mkspeech.py 檔名 段落… 正數＝說幾秒，負數＝停幾秒。 作者：ArchieKUO"""
import os, sys, wave
w = wave.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "talk.wav")); t = w.readframes(10**8)[32000 * 12 // 10:32000 * 235 // 10]
o = b""; at = 0
for x in map(float, sys.argv[2:]):
    n = int(abs(x) * 16000) * 2
    if x < 0: o += bytes(n); continue
    while n: k = t[at:at + n]; o += k; n -= len(k); at = (at + len(k)) % len(t)
w = wave.open(sys.argv[1], "wb"); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(o); w.close()

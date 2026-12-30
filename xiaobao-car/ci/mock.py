"""Stands in for Gemini in the emulator test: calls the tools once it has heard about 2 seconds of sound, then answers with a tone."""
import os, time, asyncio, base64, json, math, struct, websockets
PCM = pcm = b"".join(struct.pack("<h", int(8000*math.sin(i/24000*440*6.283))) for i in range(24000*3))
def J(o): return json.dumps(o, ensure_ascii=False)
async def sound(ws, n):
    ws.busy = max(getattr(ws, "busy", 0), time.time()) + n / 48000
    pcm = PCM * (n // len(PCM) + 1)
    for i in range(0, n, 9600):
        await ws.send(J({"serverContent": {"modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": base64.b64encode(pcm[i:i+9600]).decode()}}]}}}))
async def talker(ws, st):
    """v4.0 起小寶自己判斷他說完了沒，要真的有人說話才會有回答：該說話的時候，在模擬車機裡放一句 yes.wav"""
    await asyncio.sleep(1.5)
    while True:
        if (st["done"] == 0 or os.path.exists("script.json")) and not os.path.exists("hold") and not st["on"] and time.time() > max(getattr(ws, "busy", 0) + 1, st["quiet"]):
            st["quiet"] = time.time() + 7; print("TALK", flush=True)
            await (await asyncio.create_subprocess_shell("adb shell am broadcast -n com.archiekuo.xiaobao/app.xiaobao.WakeReceiver --es wav /data/local/tmp/yes.wav >/dev/null 2>&1")).wait()
        await asyncio.sleep(.3)
async def h(ws):
    job = []
    try: await h2(ws, job)
    except websockets.ConnectionClosed: pass
    finally: [j.cancel() for j in job]; print("CLOSED", flush=True)
async def h2(ws, job):
    s = json.loads(await ws.recv())["setup"]; fs = [f["name"] for t in s.get("tools", []) for f in t.get("functionDeclarations", [])]
    print("ENGLISH" if "ONLY IN AMERICAN" in json.dumps(s, ensure_ascii=False) else "", "SETUP", s["model"], s["generationConfig"]["speechConfig"]["voiceConfig"]["prebuiltVoiceConfig"], fs, s.get("realtimeInputConfig"), flush=True)
    await ws.send(J({"setupComplete": {}})); n = loud = 0; done = 0; say = None; text = None
    manual = ((s.get("realtimeInputConfig") or {}).get("automaticActivityDetection") or {}).get("disabled", False); st = {"on": False, "done": 0, "quiet": 0}
    if os.path.exists("heards.json"):
        q = json.load(open("heards.json")); say = q.pop(0) if q else ""; json.dump(q, open("heards.json", "w")) if q else os.remove("heards.json"); print("HEARDS", say, flush=True)
    print("PROMPT", s["systemInstruction"]["parts"][0]["text"], flush=True)
    if manual and say is None and s.get("tools"): job.append(asyncio.ensure_future(talker(ws, st)))
    async for m in ws:
        o = json.loads(m); go = False
        if "toolResponse" in o:
            for r in o["toolResponse"]["functionResponses"]: print("TOOLRESP", r["id"], r["name"], J(r["response"])[:160], flush=True)
            await sound(ws, len(pcm))
            await ws.send(J({"serverContent": {"outputTranscription": {"text": getattr(ws, "say", "明天下午可能會下雨，出門記得帶傘喔。")}}})); await ws.send(J({"serverContent": {"turnComplete": True}})); continue
        ri = o["realtimeInput"]
        if "activityStart" in ri: st["on"] = True; loud = 0; text = None; continue
        if "activityEnd" in ri:
            st["on"] = False
            if text: ri = {"text": text}; print("SAY", text, flush=True)
            elif say is not None:
                if say and n < 25: await ws.send(J({"serverContent": {"inputTranscription": {"text": say}}}))
                continue
            else: go = True; print("HEARD loud", loud, flush=True); print("FRAMES 100 loud", loud, flush=True)
        elif "text" in ri and manual: text = ri["text"]; continue
        if "text" in ri:
            if not manual: print("SAY", ri["text"], flush=True)
            await sound(ws, 60000)
            await ws.send(J({"serverContent": {"outputTranscription": {"text": ri["text"]}}})); await ws.send(J({"serverContent": {"turnComplete": True}})); continue
        if not go:
            if "audio" not in ri: continue
            a = base64.b64decode(ri["audio"]["data"]); v = struct.unpack("<%dh" % (len(a)//2), a); n += 1
            if max(map(abs, v), default=0) > 500: loud += 1
        if say is not None:
            if n == 25 and say: await ws.send(J({"serverContent": {"inputTranscription": {"text": say}}}))
            continue
        if manual and not go: continue
        if go and (os.path.exists("hold") or done and not os.path.exists("script.json")):
            await ws.send(J({"serverContent": {"outputTranscription": {"text": "嗯，我知道了。"}}})); await sound(ws, 48000); await ws.send(J({"serverContent": {"turnComplete": True}})); continue
        if n == 100 and not manual: print("FRAMES 100 loud", loud, flush=True)
        if (go or done == 0 and n >= 20 or os.path.exists("script.json") and n >= 20) and not os.path.exists("hold"):
            done = st["done"] = 1
            if os.path.exists("script.json"):
                k = json.load(open("script.json")); os.remove("script.json"); print("SCRIPT", J(k), "loud", loud, flush=True)
                await ws.send(J({"serverContent": {"inputTranscription": {"text": k["heard"]}}}))
                if k.get("calls"): await ws.send(J({"toolCall": {"functionCalls": [{"id": "c%d" % i, "name": c[0], "args": c[1]} for i, c in enumerate(k["calls"])]}})); ws.say = k.get("say", "好了"); continue
                await ws.send(J({"serverContent": {"outputTranscription": {"text": k["say"]}}})); await sound(ws, 48000 * k.get("sec", 3)); await ws.send(J({"serverContent": {"turnComplete": True}})); continue
            if os.path.exists("voice"):
                os.remove("voice"); print("ASK new voice", flush=True)
                await ws.send(J({"toolCall": {"functionCalls": [{"id": "v1", "name": "change_voice", "args": {"voice": "next"}}]}})); continue
            if os.path.exists("twice"):
                t = "新店現在十四度，下毛毛雨。"
                await ws.send(J({"serverContent": {"inputTranscription": {"text": "現在外面幾度"}}}))
                for x in (t, "現在新店十四度，下著毛毛雨。"):
                    await ws.send(J({"serverContent": {"outputTranscription": {"text": x}}})); await sound(ws, 48000); await ws.send(J({"serverContent": {"turnComplete": True}}))
                print("SAID TWICE", flush=True); continue
            if os.path.exists("english"):
                ans = "The Great Barrier Reef is the largest coral reef system in the world. It stretches for over two thousand kilometers along the coast of Australia, and it is home to thousands of kinds of fish. Many people visit it every year to go diving, but warmer water has been hurting the coral, so scientists are trying different ways to protect it."
                await ws.send(J({"serverContent": {"inputTranscription": {"text": "Tell me about the reef"}}}))
                for w in ans.split(" "): await ws.send(J({"serverContent": {"outputTranscription": {"text": w + " "}}})); await asyncio.sleep(.05)
                await sound(ws, 48000 * 6)
                await ws.send(J({"serverContent": {"inputTranscription": {"text": " Tell me more about the coral in Australia"}}}))      # late words, while it is speaking
                await sound(ws, 48000 * 14); await ws.send(J({"serverContent": {"turnComplete": True}})); print("ENGLISH ANSWER", flush=True); continue
            if os.path.exists("screenoff"):
                await ws.send(J({"toolCall": {"functionCalls": [{"id": "s1", "name": "screen", "args": {"state": "off"}}, {"id": "s2", "name": "end_conversation", "args": {}}]}})); print("SCREEN OFF", flush=True); continue
            if os.path.exists("half"):
                await ws.send(J({"serverContent": {"inputTranscription": {"text": "說一個故事"}}}))
                await ws.send(J({"serverContent": {"outputTranscription": {"text": "從前有一個小村子，村子旁邊有一條很清的河。河裡住著一隻老烏龜，牠最喜歡在下午曬太陽，聽孩子們唱歌。後來下了一場大雨，河水漲得很高，老烏龜就背著孩子們過河，大家都平安回家。"}}})); await sound(ws, 48000 * 4)
                await ws.send(J({"serverContent": {"turnComplete": True}})); print("HALF", flush=True); continue
            if os.path.exists("spanish"):
                await ws.send(J({"serverContent": {"inputTranscription": {"text": "現在外面幾度"}}}))
                await ws.send(J({"serverContent": {"outputTranscription": {"text": "Hola, ahora en la ciudad hay catorce grados y está lloviendo."}}})); await sound(ws, 48000)
                await ws.send(J({"serverContent": {"turnComplete": True}})); print("SPANISH", flush=True); continue
            if os.path.exists("long"):
                print("LONG answer", flush=True)
                for _ in range(5): await sound(ws, len(pcm))
                await ws.send(J({"serverContent": {"turnComplete": True}})); continue
            print("REPLY frames", n, "loud", loud, flush=True)
            await ws.send(J({"serverContent": {"inputTranscription": {"text": "明天會下雨嗎"}}}))
            await ws.send(J({"toolCall": {"functionCalls": [{"id": "a1", "name": "get_weather", "args": {"place": "台北", "latitude": 25.04, "longitude": 121.56}},
                {"id": "a2", "name": "get_news", "args": {"topic": "us"}}]}}))
async def main():
    os.system("adb push tests/yes.wav /data/local/tmp/yes.wav >/dev/null; adb shell chmod 666 /data/local/tmp/yes.wav")
    async with websockets.serve(h, "0.0.0.0", 8765): await asyncio.Future()
asyncio.run(main())

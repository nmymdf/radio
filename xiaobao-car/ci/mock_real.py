"""像真的 Gemini 和像真的網路：依聲音自己判斷他說完了沒，並且可以斷線、卡住、變慢。 作者：ArchieKUO  v4.0 第 2 步

手機熱點 = proxy()，小寶連到 8765；Gemini = gem()，躲在後面。
劇本放在 real.json（每次連線時讀），例如 {"events": {"2": "cut"}, "answers": {"1": ["他說的話", "小寶的回答"]}}
平常像真的 Gemini：聲音很快送完，先說 generationComplete，等播完才說 turnComplete（nogen：不說 generationComplete；instant：馬上說 turnComplete）。
speech：回答用真人說話聲。flip：中文的小寶聽到英文、英文的 BoBo 聽到中文。still：用文字問它，它還是安靜。nohandle：不給接回的號碼。
events 的數字是「這個劇本裡，伺服器第幾次聽完一句話」，那一刻發生：
  cut 熱點斷掉（連線馬上斷）      freeze 卡住（連線還在，什麼都過不去）   freeze:8 卡住 8 秒後恢復
  mute 這句 Gemini 沒有回應       goaway Gemini 說時間到了，五秒後關線     half 回答到一半卡住
  silent 聽到了字卻不回答                 twice 沒有新的話，又多回答一次
up：上傳每秒最多幾 KB。refuse：前幾次連線在準備好之前就斷。nomanual：不接受小寶自己判斷。badhandle：不讓它接回原來的對話。
小寶自己判斷說完了沒的時候（activityStart/End），照官方的規矩嚴格檢查：兩句話中間送聲音就斷線（1007）。
"""
import asyncio, base64, json, math, os, ssl, struct, sys, time, websockets
if hasattr(sys.stdout, "reconfigure"): sys.stdout.reconfigure(encoding="utf-8")
TONE = b"".join(struct.pack("<h", int(8000 * math.sin(i / 24000 * 440 * 6.283))) for i in range(24000))
def speech():
    """回音測試用：小寶的回答要像人在說話，不能只是嗶一聲。tests/talk.wav 從 16000 換成 24000"""
    import wave
    w = wave.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../tests/talk.wav")); d = w.readframes(16000 * 21)[38400:]; v = struct.unpack("<%dh" % (len(d) // 2), d)
    return struct.pack("<%dh" % (len(v) * 3 // 2), *(v[i * 2 // 3] for i in range(len(v) * 3 // 2)))
SPEECH = speech()
def piece(i): return SPEECH[i * 9600 % (len(SPEECH) - 9600) // 2 * 2:][:9600] if conf().get("speech") else TONE[:9600]
def J(o): return json.dumps(o, ensure_ascii=False)
def note(*a): print("%.2f" % time.time(), *a, flush=True)
def conf():
    try: return json.load(open("real.json", encoding="utf-8"))
    except Exception: return {}
class Net:
    frozen = 0.0; pipes = set(); name = None; turns = 0; tries = 0
def freeze(sec): Net.frozen = time.time() + sec; note("NET 卡住", sec, "秒")
def cut():
    note("NET 斷線")
    for w in list(Net.pipes): w.transport.abort()
def scene():
    c = conf()
    if c.get("name") != Net.name: Net.name = c.get("name"); Net.turns = Net.tries = 0; Net.frozen = 0.0; [w.transport.abort() for w in list(Net.pipes)]      # 上一個情形的舊連線整條丟掉
    return c

async def proxy(r, w):
    scene()                                                # 換下一個情形時，先把上一個的「卡住」解除
    try: r2, w2 = await asyncio.open_connection("127.0.0.1", 8770)
    except OSError: w.close(); return
    Net.pipes |= {w, w2}
    async def pipe(a, b, up):
        due = time.time()
        try:
            while True:
                d = await a.read(2048)
                if not d: break
                while time.time() < Net.frozen: await asyncio.sleep(.05)
                rate = conf().get("up", 0) if up else 0
                if rate:                                   # 熱點只上得去這麼快，後面的只能排隊
                    due = max(due, time.time()) + len(d) / (rate * 1000.0)
                    await asyncio.sleep(max(0, due - time.time()))
                b.write(d); await b.drain()
        except (OSError, asyncio.CancelledError): pass
        finally:
            for x in (w, w2):
                Net.pipes.discard(x)
                try: x.close()
                except Exception: pass
    await asyncio.gather(pipe(r, w2, True), pipe(r2, w, False))

async def gem(ws):
    s = json.loads(await ws.recv())["setup"]; cfg = s.get("realtimeInputConfig") or {}
    aad = cfg.get("automaticActivityDetection") or {}; manual = aad.get("disabled", False)
    c = scene()
    if not s.get("tools"): note("VOICE 準備短句的連線，不理"); await ws.send(J({"setupComplete": {}})); await asyncio.sleep(1); return
    Net.tries += 1
    note("SETUP 第", Net.tries, "次連線", "附完整設定" if cfg else "★沒有附設定（不要插話、停頓 1.1 秒都沒了）", J(cfg))
    if Net.tries <= c.get("refuse", 0): note("REFUSE 準備好之前就斷"); ws.transport.abort(); return
    sysText = J(s.get("systemInstruction")); eng = "ONLY IN AMERICAN" in sysText
    if "他：" in sysText: note("PROMPT 附上了剛才聊的")
    h = (s.get("sessionResumption") or {}).get("handle")
    if h: note("RESUME 接回", h)
    if manual and c.get("nomanual"): note("REFUSE 不收自己判斷"); await ws.close(1007, "Request contains an invalid argument."); return
    if h and c.get("badhandle"): note("REFUSE 接不回去"); await ws.close(1008, "BidiGenerateContent session not found"); return
    hush = aad.get("silenceDurationMs", 500); noint = cfg.get("activityHandling") == "NO_INTERRUPTION"
    await ws.send(J({"setupComplete": {}})); note("READY")
    job = None; st = {"on": False, "loud": 0, "still": 0, "text": "", "keep": 0, "all": False}; heard = 0.0

    async def answer(n, sec, t_end):
        ev = str(conf().get("events", {}).get(str(n), "")); k = conf().get("answers", {}).get(str(n), {})
        if ev == "cut": cut(); return
        if ev.startswith("freeze"): freeze(float(ev.split(":")[1]) if ":" in ev else 9999)
        if ev == "mute": note("MUTE 這句不回應"); return
        if ev == "goaway":
            note("GOAWAY"); await ws.send(J({"goAway": {"timeLeft": "5s"}})); await asyncio.sleep(5); note("GOAWAY 關線"); await ws.close(1008, "The connection was aborted: session time limit"); return
        if conf().get("flip"): k = dict(k, heard="現在外面幾度" if eng else "Please tell me about the news")
        words = k.get("heard", "這是第%s句我說了%s個字" % ("一二三四五六七八九十甲乙丙丁戊己庚辛壬癸"[(n - 1) % 20], "很多"))
        say = k.get("say", "第%s個回答，" % "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸"[(n - 1) % 20] + ["天空很藍白雲很高", "山上開滿紅色花朵", "海邊有人正在釣魚", "城裡新開一間書店"][n % 4])
        await asyncio.sleep(.6)
        if words: await ws.send(J({"serverContent": {"inputTranscription": {"text": words}}}))
        if ev == "silent": note("SILENT 只聽不答"); await ws.send(J({"serverContent": {"turnComplete": True}})); return
        if k.get("calls"): await ws.send(J({"toolCall": {"functionCalls": [{"id": "c%d" % i, "name": x[0], "args": x[1]} for i, x in enumerate(k["calls"])]}})); return
        total = int(k.get("sec", 2) * 48000) // 9600; note("ANSWER", n, say[:40]); began = time.time()
        for i in range(total):
            a = len(say) * i // total; b = len(say) * (i + 1) // total
            if say[a:b]: await ws.send(J({"serverContent": {"outputTranscription": {"text": say[a:b]}}}))
            await ws.send(J({"serverContent": {"modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": base64.b64encode(piece(i)).decode()}}]}}}))
            if ev.startswith("half") and i == total // 2: freeze(float(ev.split(":")[1]) if ":" in ev else 9999)
            await asyncio.sleep(k.get("pace", .05))
        await over(began + total * .2, n); await handoff()
        if ev == "twice":
            await asyncio.sleep(3); note("沒有新的話又回答一次"); await speak("這是多出來的一段話沒有人問", 2, .05); await ws.send(J({"serverContent": {"turnComplete": True}}))
    async def over(at, n):
        st["all"] = True
        if not conf().get("nogen") and not conf().get("instant"): await ws.send(J({"serverContent": {"generationComplete": True}})); note("SENT 聲音都送完了")
        if not conf().get("instant"): await asyncio.sleep(max(0, at - time.time()))
        await ws.send(J({"serverContent": {"turnComplete": True}})); note("ANSWERED", n)
    async def handoff():
        if "sessionResumption" in s and not conf().get("nohandle"): await ws.send(J({"sessionResumptionUpdate": {"newHandle": "h%d" % int(time.time() * 10), "resumable": True}}))
    async def speak(say, sec, pace):
        total = int(sec * 48000) // 9600
        for i in range(total):
            a = len(say) * i // total; b = len(say) * (i + 1) // total
            if say[a:b]: await ws.send(J({"serverContent": {"outputTranscription": {"text": say[a:b]}}}))
            await ws.send(J({"serverContent": {"modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": base64.b64encode(piece(i)).decode()}}]}}})); await asyncio.sleep(pace)
    async def reply(text, say):
        await asyncio.sleep(.6)
        if conf().get("still"): note("STILL 保持安靜"); await ws.send(J({"serverContent": {"turnComplete": True}})); return
        note("ANSWER 文字", say); began = time.time(); await speak(say, 2, .05); await over(began + 2, "文字"); await handoff()

    def done():
        nonlocal job
        st["all"] = False; Net.turns += 1; note("HEARD 第", Net.turns, "句，聽到有聲音的部分 %.1f 秒" % (st["loud"] / 10)); job = asyncio.ensure_future(answer(Net.turns, st["loud"] / 10, time.time()))
        st.update(on=False, loud=0, still=0)
    try:
        async for m in ws:
            o = json.loads(m)
            if "toolResponse" in o: note("TOOLRESP", J(o)[:200]); job = asyncio.ensure_future(reply("", "查到了，結果是明天會下雨")); continue
            ri = o.get("realtimeInput", {})
            if "text" in ri:
                note("TEXT", ri["text"][:80])
                if manual: st["text"] = ri["text"]                  # 自己判斷的時候，文字也要包在 activityStart/End 裡才算數
                else: job = asyncio.ensure_future(reply(ri["text"], "收到文字了，這是接下去的回答"))
                continue
            if "activityStart" in ri:
                if not manual: note("違規 activityStart"); await ws.close(1007, "Explicit activity control is not supported when automatic activity detection is enabled."); return
                if job and not job.done():                          # 他又接著說：前半句的回答丟掉，前半句的話留著
                    job.cancel(); note("INTERRUPTED"); st["keep"] = 0 if st["all"] else st["loud"]; await ws.send(J({"serverContent": {"interrupted": True}})); await ws.send(J({"serverContent": {"turnComplete": True}}))
                else: st["keep"] = 0
                st.update(on=True, loud=st["keep"], still=0, text=""); note("activityStart，已收到 %.1f 秒的聲音" % heard); continue
            if "activityEnd" in ri:
                st["on"] = False
                if st["text"]: job = asyncio.ensure_future(reply(st["text"], "收到文字了，這是接下去的回答"))
                else: k = st["loud"]; done(); st["loud"] = k
                continue
            if "audioStreamEnd" in ri: continue
            if "audio" not in ri: continue
            a = base64.b64decode(ri["audio"]["data"]); v = struct.unpack("<%dh" % (len(a) // 2), a); heard += len(v) / 16000
            big = max(map(abs, v), default=0) > 500
            if manual:
                if not st["on"]: note("違規 兩句話中間送了聲音"); await ws.close(1007, "Request contains an invalid argument."); return
                st["loud"] += big; continue
            if big:
                if not st["on"]:
                    st.update(on=True, loud=0, still=0); note("SPEECH 開始，已收到 %.1f 秒的聲音" % heard)
                    if job and not job.done() and not noint:
                        job.cancel(); note("INTERRUPTED"); await ws.send(J({"serverContent": {"interrupted": True}}))
                st["loud"] += 1; st["still"] = 0
            elif st["on"]:
                st["still"] += 1000 * len(v) // 16000
                if st["still"] >= hush: done()
    except websockets.ConnectionClosed: pass
    finally:
        if job: job.cancel(); await asyncio.gather(job, return_exceptions=True)
        note("CLOSED 共收到 %.1f 秒的聲音" % heard)

async def main():
    async with websockets.serve(gem, "127.0.0.1", 8770, ping_interval=None, compression=None):
        servers = [await asyncio.start_server(proxy, "0.0.0.0", 8765)]
        if os.path.exists("fake.pem"):                     # 給正式版用：假裝是 Google 的主機（憑證只裝在模擬車機裡）
            x = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); x.load_cert_chain("fake.pem", "fake.key"); servers.append(await asyncio.start_server(proxy, "0.0.0.0", 8443, ssl=x))
        note("READY TO SERVE"); await asyncio.Future()
if __name__ == "__main__": asyncio.run(main())

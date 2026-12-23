# 完整的「假手機」：照手機版 v0.8 的規則配對（掃碼）、廣播、提供檔案。作者：ArchieKUO
# 用法：pigeon_phone.py 檔案資料夾 紀錄檔 配對碼 模式(join=手機已有別的裝置, adopt=手機第一次配對)
import hashlib, hmac, json, os, socket, sys, threading, time
ROOT, LOG, CODE, MODE = sys.argv[1:5]
CAR = '127.0.0.1'; CAR_TCP = 46455; CAR_UDP = 46454   # adb forward 到車機的 45455；廣播故意送不到
ME, NAME = 'phonetest0000001', 'S23 測試'
p = CODE.strip().split('|'); carkey, carid = p[1], p[2]
key = carkey if MODE == 'adopt' else 'PHONEKEY' + 'x' * 24
L = open(LOG, 'a')
def log(*a): L.write(time.strftime('%X ') + ' '.join(map(str, a)) + '\n'); L.flush()
def mac(k, m): return hmac.new(k.encode(), m.encode(), hashlib.sha256).hexdigest()[:32]
now = lambda: int(time.time() * 1000)
files = {}
for dp, _, fs in os.walk(ROOT):
    for f in fs:
        full = os.path.join(dp, f); rel = os.path.relpath(full, ROOT)
        files[rel] = {"p": rel, "s": os.path.getsize(full), "m": int(os.path.getmtime(full) * 1000), "h": hashlib.sha256(open(full, 'rb').read()).hexdigest(), "v": now()}
def hdr(c):
    b = b''
    while not b.endswith(b'\n'):
        x = c.recv(1)
        if not x: raise IOError('closed')
        b += x
    return json.loads(b.decode())
def req(op, k, **kw):
    ts = now(); r = {"op": op, "id": ME, "ts": ts, "p": "", "off": 0, "name": NAME, "mac": mac(k, f"{op}|{ME}|{ts}||0")}; r.update(kw)
    c = socket.create_connection((CAR, CAR_TCP), 5); c.settimeout(8)
    c.sendall((json.dumps(r) + '\n').encode()); h = hdr(c); c.close(); return h
def serve(c, a):
    try:
        r = hdr(c); good = r.get('mac') == mac(key, f"{r.get('op')}|{r.get('id')}|{r.get('ts')}|{r.get('p','')}|{r.get('off',0)}")
        log('TCP 收到', r.get('op'), r.get('p', ''), '簽章', 'OK' if good else '不符', 'from', a)
        if not good: c.sendall(b'{"ok":false,"err":"not_paired"}\n'); return
        if r['op'] == 'list':
            b = json.dumps({"name": NAME, "files": list(files.values()), "tombs": []}, ensure_ascii=False).encode()
            c.sendall((json.dumps({"ok": True, "len": len(b)}) + '\n').encode() + b)
        elif r['op'] == 'get':
            f = files[r['p']]; d = open(os.path.join(ROOT, r['p']), 'rb').read()[int(r.get('off', 0)):]
            log('  從', r.get('off'), '開始傳，共', f['s'])
            c.sendall((json.dumps({"ok": True, "hash": f['h'], "len": len(d)}) + '\n').encode())
            cut = os.path.exists('cut.flag') and len(d) > 5_000_000
            for i in range(0, len(d), 262144):
                if cut and i > len(d) * 0.4:
                    log('  *** 傳到一半，手機突然斷線 ***'); os.remove('cut.flag'); os._exit(0)
                c.sendall(d[i:i + 262144])
                if len(d) > 5_000_000: time.sleep(0.12)
        else: c.sendall((json.dumps({"ok": True, "name": NAME}, ensure_ascii=False) + '\n').encode())
    except Exception as e: log('serve err', repr(e))
    finally: c.close()
def tcp():
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(('0.0.0.0', 45455)); s.listen(8)
    while True:
        c, a = s.accept(); threading.Thread(target=serve, args=(c, a), daemon=True).start()
def beacon(r=0):
    ts = now(); m = {"t": "b", "id": ME, "ts": ts, "name": NAME, "r": r, "ks": SINCE, "mac": mac(key, f"b|{ME}|{ts}")}
    u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); u.sendto(json.dumps(m).encode(), (CAR, CAR_UDP)); u.close()
def udp():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(('0.0.0.0', 45454))
    seen = 0
    while True:
        d, a = s.recvfrom(4096)
        try: j = json.loads(d)
        except Exception: continue
        if j.get('id') == ME: continue
        good = j['mac'] == mac(key, f"b|{j['id']}|{j['ts']}"); seen += 1
        if seen < 40: log('UDP 收到車機廣播', j.get('name'), '簽章', 'OK' if good else '不符', 'r=', j.get('r'), a)
SINCE = now()
threading.Thread(target=tcp, daemon=True).start(); threading.Thread(target=udp, daemon=True).start(); time.sleep(1)
log('掃碼', MODE, 'ips=', p[4], 'theyHave=', p[3])
if MODE == 'join':
    try: log('join 回應', req('join', carkey, newkey=key))
    except Exception as e: log('join 失敗', repr(e))
MUTE = os.environ.get('MUTE') == '1'
t0 = time.time()
while True:
    if not MUTE:
        try: beacon()
        except Exception as e: log('beacon err', repr(e))
    if os.path.exists('notify.flag'):
        os.remove('notify.flag')
        try: log('notify 回應', req('notify', key))
        except Exception as e: log('notify 失敗', repr(e))
    time.sleep(5)

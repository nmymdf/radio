# 飛鴿傳書測試用的「假手機」：用同一套格式把同步區的檔案提供給車機拿。作者：ArchieKUO
import hashlib, json, os, socket, sys, threading, time
ROOT = sys.argv[1]
files = []
for dp, _, fs in os.walk(ROOT):
    for f in fs:
        full = os.path.join(dp, f); rel = os.path.relpath(full, ROOT).replace(os.sep, '/')
        h = hashlib.sha256(open(full, 'rb').read()).hexdigest()
        files.append({"p": rel, "s": os.path.getsize(full), "m": int(os.path.getmtime(full) * 1000), "h": h, "v": int(time.time() * 1000)})
byp = {f["p"]: f for f in files}
log = open(sys.argv[2], 'a')
def hdr(c):
    b = b''
    while not b.endswith(b'\n'):
        x = c.recv(1)
        if not x: raise IOError('closed')
        b += x
    return json.loads(b.decode())
def send(c, h, body=b''):
    c.sendall((json.dumps(h) + '\n').encode() + body)
def serve(c):
    try:
        r = hdr(c); op = r.get('op'); log.write(f"{time.strftime('%X')} {op} {r.get('p','')} off={r.get('off')}\n"); log.flush()
        if op == 'list':
            body = json.dumps({"name": "測試手機", "files": files, "tombs": []}, ensure_ascii=False).encode()
            send(c, {"ok": True, "len": len(body)}, body)
        elif op == 'get':
            f = byp.get(r['p']); off = int(r.get('off', 0))
            data = open(os.path.join(ROOT, f['p']), 'rb').read()[off:]
            send(c, {"ok": True, "hash": f['h'], "len": len(data)})
            # 慢慢送，讓畫面看得到進度
            for i in range(0, len(data), 256 * 1024):
                c.sendall(data[i:i + 256 * 1024]); time.sleep(0.15 if len(data) > 5_000_000 else 0)
        else:
            send(c, {"ok": True})
    except Exception as e:
        log.write(f"err {e}\n"); log.flush()
    finally:
        c.close()
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(('0.0.0.0', 45455)); s.listen(8)
while True:
    c, _ = s.accept(); threading.Thread(target=serve, args=(c,), daemon=True).start()

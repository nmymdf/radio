#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.6＋車機桌面 v2.7，逐項測試 — 作者：ArchieKUO
OUT=results; mkdir -p $OUT; R=$OUT/report.txt; X=com.archiekuo.xiaobao; H=com.archiekuo.carhome
shot() { sleep ${2:-1}; adb exec-out screencap -p > $OUT/$1.png; }
tap() { adb shell input tap $1 $2; }
home() { adb shell input keyevent 3; }
back() { adb shell input keyevent 4; }
findText() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  python3 - "$1" "${2:-exact}" <<'PY'
import re, sys
t, mode = sys.argv[1], sys.argv[2]
try: xml = open('/tmp/ui.xml', encoding='utf-8').read()
except Exception: sys.exit(0)
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    vals = re.findall(r'(?:text|content-desc)="([^"]*)"', n)
    ok = any(v == t for v in vals) if mode == 'exact' else any(v.startswith(t) for v in vals)
    if ok:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
}
tapText() {
  local xy; xy=$(findText "$1" "$2")
  if [ -n "$xy" ]; then tap $xy; echo "tapText OK: $1 @ $xy"; else echo "tapText MISSING: $1"; fi
}

say() { echo "$1" | tee -a $R; }
pass() { say "  通過  $1"; }
fail() { say "××失敗  $1"; }
log() { adb logcat -d -v time -s xiaobao:I STUB:I CarHomeCmd:I CarHomeUSB:I; }
# 等記錄出現某句話：wait 句子 秒
wait_() { for i in $(seq ${2:-15}); do log | tail -n +$((MARK+1)) | grep -qE "$1" && return 0; sleep 1; done; return 1; }
mark() { MARK=$(log | wc -l); }
app() { adb shell am start -n $X/app.xiaobao.MainActivity "$@" >/dev/null; }
# 直接做一個功能：t 說明 工具 參數 小寶回報要有的字 [替身App要收到的字]
t() { mark; app --es tool "$2" --es args "'$3'" --ez bg true
  if wait_ "TOOL $2 → .*$4" ${T:-25}; then
    if [ -n "$5" ] && ! wait_ "$5" 12; then fail "$1（App 沒收到：$5）"; log | tail -5 >> $R; else pass "$1"; fi
  else fail "$1"; log | tail -n +$((MARK+1)) | tail -6 | cut -c1-400 >> $R; fi; sleep ${S:-1}; }
status() { mark; app --es tool car_status --es args "'{}'" --ez bg true; wait_ "TOOL car_status" 15; log | grep "TOOL car_status" | tail -1 | sed 's/.*→ //'; sleep 1; }
is() { local s; s=$(status); if echo "$s" | grep -qE "$2"; then pass "$1"; else fail "$1：$s"; fi; }
# 正在播放嗎（系統的播放狀態 3＝播放中）
playing() { adb shell dumpsys media_session | grep -A12 "$1" | grep -oE "state=PlaybackState \{state=[0-9]" | head -1 | grep -o "[0-9]$"; }
plays() { for i in $(seq 12); do [ "$(playing $2)" = "$3" ] && { pass "$1"; return; }; sleep 1; done; fail "$1（狀態 $(playing $2)，要 $3）"; }
# 對話劇本：寫好後按圓球
dlg() { echo "$1" > script.json; }
ballwin() { adb shell dumpsys window windows | grep -A28 "Window{[0-9a-f]* u0 $X}:" | grep -o "mFrame=\[[-0-9]*,[-0-9]*\]\[[-0-9]*,[-0-9]*\]" | head -1; }
BALL="1208 330"
mk() { ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=$2:duration=60" ${3:+-metadata title="$3"} ${4:+-metadata artist="$4"} -b:a 96k "$1" </dev/null; }

listen() { adb shell cmd notification allow_listener $H/$H.shield.ShieldWatcher >/dev/null 2>&1; adb shell settings put secure enabled_notification_listeners $H/$H.shield.ShieldWatcher; }
adb root; sleep 3; adb wait-for-device; adb shell settings put system accelerometer_rotation 0; adb logcat -G 8M
adb shell getprop ro.build.version.release > $OUT/android.txt
say "== 1 安裝：先裝 v2.1，再直接蓋 v2.7"
for a in radio carhome-v2.1; do adb install -r -g apks/$a.apk | tail -1; done
for a in apks/stub-*.apk; do adb install -r $a 2>&1 | tail -1 | tee -a $OUT/install.txt; done
adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
# 歌：有標籤的、只有簡體檔名的、英文的、放在 USB 的、看不出名字的
mk a1.mp3 300 月亮代表我的心 鄧麗君; mk a2.mp3 330; mk a3.mp3 360 "Yesterday Once More" Carpenters; mk a4.mp3 390 家後 江蕙; mk a5.mp3 420 "夜來香" 李香蘭; mk a6.mp3 450 小城故事 鄧麗君
adb shell mkdir -p /sdcard/Music/邓丽君 /sdcard/Music/台語
adb push a1.mp3 /sdcard/Music/a1.mp3; adb push a2.mp3 "/sdcard/Music/邓丽君/甜蜜蜜.mp3"; adb push a3.mp3 /sdcard/Music/a3.mp3; adb push a4.mp3 /sdcard/Music/台語/a4.mp3; adb push a5.mp3 /sdcard/Music/Track01.mp3
SDK=$(adb shell getprop ro.build.version.sdk | tr -d '\r'); say "Android $(cat $OUT/android.txt)"
[ $SDK -lt 28 ] && { adb shell sm set-force-adoptable true; sleep 12; }
[ $SDK -lt 26 ] && home() { adb shell am start -n $H/.MainActivity -c android.intent.category.HOME >/dev/null; }
UUID=$(adb shell sm list-volumes public | tr -d '\r' | awk '{print $3}' | head -1); echo "usb=$UUID"
adb push a6.mp3 /data/local/tmp/; adb shell "mkdir -p /mnt/media_rw/$UUID/我的音樂; cp /data/local/tmp/a6.mp3 /mnt/media_rw/$UUID/我的音樂/小城故事.mp3"
# 一半的歌讓系統掃描（有歌名歌手），Track01 和 USB 的不掃描，要桌面自己讀
for f in /sdcard/Music/a1.mp3 /sdcard/Music/a3.mp3 /sdcard/Music/台語/a4.mp3; do adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$f" >/dev/null; done
listen
home; sleep 14; tap 170 230; sleep 2; shot 01-舊版v2.1
adb install -r apks/carhome.apk | tee -a $OUT/install.txt | grep -q Success && pass "v2.7 直接蓋過 v2.1" || fail "v2.7 蓋不過 v2.1"
adb install -r apks/xiaobao-test.apk | grep -q Success && pass "小寶裝得起來" || fail "小寶裝不起來"
adb shell dumpsys package $X | grep -E "RECORD_AUDIO|SYSTEM_ALERT|READ_EXTERNAL" >> $OUT/install.txt
python3 xiaobao-car/ci/mock.py > $OUT/gemini.txt 2>&1 &
adb logcat -c; home; sleep 6; listen
app --es ws ws://10.0.2.2:8765; sleep 5; shot 02-設定頁 1
app --es key TESTKEY12345678901234567890 --ez bg true; home; sleep 5; shot 03-桌面待機的圓球 1
[ -n "$(ballwin)" ] && pass "圓球浮在桌面上 $(ballwin)" || fail "看不到圓球"

say "== 2 車機裡的歌"
t "放歌：月亮代表我的心" car_play_song '{"title":"月亮代表我的心|月亮代表我的心","artist":""}' "正在放《月亮代表我的心》"; plays "真的在播" $H 3
t "繁體說、簡體檔名：甜蜜蜜" car_play_song '{"title":"甜蜜蜜","artist":"鄧麗君|邓丽君"}' "正在放《甜蜜蜜》"
t "英文歌" car_play_song '{"title":"昨日重現|昨日重现|Yesterday Once More","artist":""}' "Yesterday Once More"
t "台語歌" car_play_song '{"title":"家後|家后","artist":"江蕙"}' "正在放《家後》"
t "USB 裡的歌" car_play_song '{"title":"小城故事","artist":""}' "正在放《小城故事》"; is "現在是這首" "小城故事"
t "說錯一點點也找得到" car_play_song '{"title":"月亮代表你的心","artist":""}' "正在放《月亮代表我的心》"
for i in $(seq 40); do log | grep -q "首歌的資料" && break; sleep 1; done; t "檔名是 Track01 也找得到（自己讀歌曲資料）" car_play_song '{"title":"夜來香|夜来香","artist":""}' "正在放《夜來香》李香蘭"
t "只說歌手：鄧麗君（含 USB、含資料夾名）" car_play_song '{"title":"","artist":"鄧麗君|邓丽君|Teresa Teng"}' "共找到 3 首"
t "沒有的歌會說沒有" car_play_song '{"title":"青花瓷","artist":"周杰倫|周杰伦"}' "error.*沒有這首歌"
A=$(status); t "下一首" car_music '{"action":"next"}' "好了"; B=$(status); [ "$A" != "$B" ] && pass "真的換了一首" || fail "沒有換歌：$B"
t "上一首" car_music '{"action":"previous"}' "好了"
t "暫停" car_music '{"action":"pause"}' "好了"; plays "真的停了" $H 2
t "繼續" car_music '{"action":"play"}' "好了"; plays "又開始播" $H 3
t "隨機播放" car_music '{"action":"shuffle_on"}' "好了"; t "照順序播" car_music '{"action":"shuffle_off"}' "好了"
home; shot 04-放歌中的桌面 3

say "== 3 收音機"
T=40 t "聽 ICRT" car_radio '{"station":"ICRT"}' "正在播電台 ICRT"; is "現在是 ICRT" "ICRT"; plays "內部音樂有停" $H 2
t "換下一台" car_music '{"action":"next"}' "好了"; sleep 2; is "換到別台了" "飛碟"
t "聽飛碟電台" car_radio '{"station":"飛碟|飞碟|UFO"}' "飛碟"
T=60 t "公開資料庫裡的電台" car_radio '{"station":"Radio Paradise"}' "Radio Paradise"
T=60 t "沒有的電台會說沒有" car_radio '{"station":"亂七八糟電台xyz"}' "error.*找不到"
t "切到車機裡的歌" car_source '{"name":"local"}' "好了"; plays "真的在播歌" $H 3
t "切到 FM" car_source '{"name":"fm"}' "FM 打開了" "收音机 打開"; plays "歌有停" $H 2

say "== 4 音量"
t "調到一半" car_volume '{"action":"set","value":50}' "音量 (4|5)[0-9]%"; t "大聲一點" car_volume '{"action":"up"}' "音量 (6|7)[0-9]%"; t "小聲一點" car_volume '{"action":"down"}' "音量 (4|5)[0-9]%"
t "FM 時靜音" car_volume '{"action":"mute"}' "停下來了"; sleep 3; log | grep -q "請 FM 離開" && pass "FM 也會停" || fail "FM 沒停"
t "換回內部音樂" car_source '{"name":"local"}' "好了"; t "靜音" car_volume '{"action":"mute"}' "停下來了"; sleep 3; t "取消靜音" car_volume '{"action":"unmute"}' "接著播了"

say "== 5 導航"
adb emu geo fix 121.5419 24.9676; sleep 2
T=40 S=4 t "去地標：台北車站（直接開始導航）" car_navigate '{"query":"台北車站"}' "開始導航到" "高德地图 收到.*KEY_TYPE=10038.*LAT=25.04"
T=40 S=4 t "去地址（交給高德搜尋）" car_navigate '{"query":"新北市新店區北新路三段100號"}' "請高德搜尋" "高德地图 收到.*KEYWORDS=新北市新店區北新路三段100號 KEY_TYPE=10036"
T=40 S=1 t "附近的店（列出三個）" car_navigate '{"query":"7-ELEVEN","near":true}' "清單"
t "去第二個" car_go_number '{"number":2}' "開始導航到" "高德地图 收到.*KEY_TYPE=10038"
t "清單沒有第九個" car_go_number '{"number":9}' "error.*清單只有"
T=40 S=4 t "找不到的地方（交給高德）" car_navigate '{"query":"阿嬤家的秘密基地xyz"}' "請高德搜尋" "KEYWORDS=阿嬤家的秘密基地xyz"
S=4 t "回家" car_nav '{"action":"home"}' "好了" "KEY_TYPE=10040"; S=4 t "去公司" car_nav '{"action":"work"}' "好了" "DEST=1.*KEY_TYPE=10040"
t "不走高速" car_nav '{"action":"no_highway"}' "重新選路" "KEY_TYPE=10005 NAVI_ROUTE_PREFER=3"; t "避開收費" car_nav '{"action":"no_toll"}' "重新選路" "NAVI_ROUTE_PREFER=1"
t "結束導航" car_nav '{"action":"stop"}' "結束導航" "KEY_TYPE=10010"; t "打開導航" car_nav '{"action":"open"}' "導航打開了" "高德地图 打開"
shot 05-圓球浮在導航上 2

say "== 6 YouTube、神盾、其他 App"
t "YouTube 找影片" car_youtube '{"query":"青花瓷 周杰倫"}' "正在播《.*青花瓷"; adb logcat -d -s ActivityManager:I ActivityTaskManager:I | grep -aE "START.*vnd.youtube" | tail -1 | tee -a $R | grep -q youtube && pass "YouTube 收到要播的影片" || fail "YouTube 沒收到影片"; shot 05b-YouTube 4; t "打開 YouTube" car_youtube '{}' "YouTube 打開了"
S=7 t "打開神盾（在背景）" car_shield '{"state":"on"}' "神盾正在打開" "神盾測速照相 打開"; is "桌面知道神盾開著" "神盾.:.開著"
S=2 t "關神盾" car_shield '{"state":"off"}' "神盾關了" "stub.EXIT"; is "桌面知道神盾關了" "神盾.:.關著"
t "打開藍牙電話（簡體名）" car_open_app '{"name":"藍牙電話|蓝牙电话|Bluetooth"}' "打開了" "蓝牙电话 打開"
t "沒有的 App 會列出有的" car_open_app '{"name":"臉書|脸书|Facebook"}' "error.*車機上沒有這個 App"

say "== 7 桌面"
S=2 t "換成指南針" car_clock '{"mode":"compass"}' "換成指南針了"; shot 06-指南針 1
S=2 t "換成大時鐘" car_clock '{"mode":"clock"}' "換成大時鐘了"; shot 07-大時鐘 1
S=2 t "兩個一起" car_clock '{"mode":"both"}' "一起顯示"
S=2 t "全黑桌面" car_setting '{"name":"black","value":"on"}' "好了"; shot 08-全黑 1; t "恢復藍色" car_setting '{"name":"black","value":"off"}' "好了"
S=2 t "左右對調" car_setting '{"name":"swap","value":"toggle"}' "好了"; shot 09-左右對調 1; t "換回來" car_setting '{"name":"swap","value":"toggle"}' "好了"
for n in auto_radio auto_shield auto_fm hide_status; do t "設定 $n 關" car_setting "{\"name\":\"$n\",\"value\":\"off\"}" "好了"; done
adb shell cat /data/data/$H/shared_prefs/*.xml > $OUT/prefs.txt; for n in autoRadio autoFm2 hideStatus; do grep -q "name=\"$n\" value=\"false\"" $OUT/prefs.txt && pass "設定真的存了：$n" || fail "設定沒存：$n"; done
for n in auto_radio auto_fm hide_status; do t "設定 $n 開" car_setting "{\"name\":\"$n\",\"value\":\"on\"}" "好了"; done
pg() { S=2 t "打開頁面：$2" car_page "{\"name\":\"$1\"}" "好了"; [ -n "$(findText "$3" prefix)" ] && pass "看得到「$3」" || fail "$2 頁沒出現「$3」"; }
pg settings 設定 車機桌面設定; pg weather 天氣 天氣; pg music 歌曲 內部音樂; pg apps "所有 App" 所有; pg nav 導航 說目的地; pg memory 記憶體 記憶體; pg usb "USB 資料夾" 收到的歌; pg home 桌面 設定
S=2 t "飛鴿傳書配對" car_pigeon '{"action":"pair"}' "QR Code"; shot 10-配對頁 1
T=30 t "飛鴿傳書同步（手機沒開會說原因）" car_pigeon '{"action":"sync"}' "error|開始同步"; t "飛鴿傳書關" car_pigeon '{"action":"off"}' "關了"; t "飛鴿傳書開" car_pigeon '{"action":"on"}' "開了"
home; sleep 1; echo "狀態：$(status)" >> $R

say "== 8 查資料（真的網站）"
T=40 t "天氣" get_weather '{"place":"新店","latitude":24.97,"longitude":121.54}' "濕度"; T=40 t "新聞" get_news '{"topic":"top"}' "標題"; T=40 t "上網查" search_web '{"query":"今天 汽油 價格"}' "result|摘要"; T=40 t "金價" get_price '{"symbol":"GOLD_TW"}' "銀樓|金"

say "== 9 真的對話：按圓球、說話、小寶做事、收起來"
t "先放歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; home; plays "歌在播" $H 3
adb push xiaobao-car/ci/talk1.wav /data/local/tmp/talk.wav; adb shell chmod 644 /data/local/tmp/talk.wav
touch hold; mark; app --es wav /data/local/tmp/talk.wav --ez bg true; home; sleep 1; tap $BALL; wait_ "開始聽" 8 && pass "按圓球開始聽" || fail "按圓球沒反應"
wait_ "連線成功" 15 && pass "$(log | grep 連線成功 | tail -1 | sed 's/.*: //')" || fail "連不上"; plays "聽的時候音樂讓開" $H 2; app --es wav /data/local/tmp/talk.wav --ez bg true; home; shot 11-正在聽 2
dlg '{"heard":"換成指南針","calls":[["car_clock",{"mode":"compass"}]]}'; rm hold; wait_ "換成指南針了|→ true 換成" 15 && pass "聽到「換成指南針」就換了" || fail "對話叫不動桌面"; shot 12-做好了 1
wait_ "沒人說話，收起來" 25 && pass "沒人說話自己收起來" || fail "沒有收起來"; plays "收起來後音樂回來" $H 3; shot 13-收起來 1
sleep 6; mark; dlg '{"heard":"明天會下雨嗎","say":"明天下午可能會下雨，出門記得帶傘。","sec":7}'; tap $BALL; wait_ "說完" 20; shot 14-小寶回答 1; tap 100 640; wait_ "先停下來聽" 8 && pass "說到一半按一下就停" || fail "按了不停"; sleep 1; tap 100 640; wait_ "按圓球結束" 8 && pass "再按一下結束" || fail "結束不了"; plays "音樂回來" $H 3
mark; dlg '{"heard":"放鄧麗君的歌","calls":[["car_play_song",{"title":"","artist":"鄧麗君|邓丽君"}]]}'; tap $BALL; wait_ "做好了" 25 && pass "說「放鄧麗君的歌」後馬上讓開" || fail "放歌後沒讓開"; plays "歌真的在播" $H 3; is "是鄧麗君" "鄧麗君|邓丽君|月亮|小城"
mark; dlg '{"heard":"附近的便利商店","calls":[["car_navigate",{"query":"7-ELEVEN","near":true}]],"say":"找到三家，一號最近，要去第幾個？"}'; tap $BALL; wait_ "找「7-ELEVEN」" 40; sleep 4; shot 15-三張大卡 1
dlg '{"heard":"第二個","calls":[["car_go_number",{"number":2}]]}'; wait_ "KEY_TYPE=10038" 30 && pass "說「第二個」就開始導航" || fail "說第二個沒反應"; wait_ "做好了" 20 || fail "導航後沒收起來"; sleep 2; shot 16-導航後收起來 1
mark; home; sleep 1; dlg '{"heard":"附近的便利商店","calls":[["car_navigate",{"query":"全家","near":true}]],"say":"要去第幾個？"}'; tap $BALL; wait_ "找「全家」" 40; sleep 3; tap 640 440; wait_ "KEY_TYPE=10038" 12 && pass "用手點大卡也可以" || fail "點大卡沒反應"; sleep 4
mark; home; sleep 1; dlg '{"heard":"放青花瓷","calls":[["car_play_song",{"title":"青花瓷","artist":""}]],"say":"車機裡沒有，我到 YouTube 找。"}'; tap $BALL; wait_ "失敗：車機裡沒有" 20 && pass "沒有的歌會告訴 Gemini 改用 YouTube" || fail "沒有回報"; sleep 6; grep "TOOLRESP.*car_play_song" $OUT/gemini.txt | tail -1 >> $R; adb shell am startservice -n $X/app.xiaobao.CarService -a stop >/dev/null 2>&1; app --es cmd stop --ez bg true; sleep 3
mark; home; sleep 1; dlg '{"heard":"再見","calls":[["end_conversation",{}]],"say":"掰掰。"}'; tap $BALL; wait_ "做好了" 25 && pass "說再見就結束" || fail "說再見沒結束"
grep -A3 "PROMPT" $OUT/gemini.txt | head -4 >/dev/null

python3 - <<'PY'
# 車噪：低沉的引擎聲一直都在，第 2 到 4 秒有人說話
import wave, random, math, struct
w = wave.open('xiaobao-car/ci/talk1.wav'); d = struct.unpack('<%dh' % w.getnframes(), w.readframes(w.getnframes())); random.seed(1)
y = 0.0; out = []
for i in range(16000 * 60):
    y = y * 0.97 + random.gauss(0, 170); s = y + 500 * math.sin(i / 16000 * 90 * 6.283)
    if 32000 <= i < 32000 + min(len(d), 32000): s += d[i - 32000] * 1.3
    out.append(max(-32768, min(32767, int(s))))
o = wave.open('noise.wav', 'wb'); o.setparams((1, 2, 16000, 0, 'NONE', '')); o.writeframes(struct.pack('<%dh' % len(out), *out)); o.close()
PY
adb push noise.wav /data/local/tmp/noise.wav; adb shell chmod 644 /data/local/tmp/noise.wav
say "== 9b 車噪"; touch hold; home; sleep 1; mark; app --es wav /data/local/tmp/noise.wav --es cmd tap --ez bg true; home; wait_ "沒人說話，收起來" 55 && pass "一直有引擎聲也會自己收起來" || { fail "有引擎聲就收不起來"; app --es cmd stop --ez bg true; }
L=$(grep "FRAMES 100" $OUT/gemini.txt | tail -1 | awk '{print $4}'); echo "10 秒裡送出有聲音的：$L 格（說話約 20 格）" >> $R; [ "${L:-99}" -ge 10 ] && [ "${L:-99}" -le 45 ] && pass "只送說話的那一段，引擎聲濾掉了" || fail "車噪過濾不對"; rm -f hold

say "== 10 出狀況的時候"
mark; app --ez realmic true --ez bg true; home; sleep 1; touch hold; tap $BALL; sleep 6; log | tail -n +$((MARK+1)) | grep -E "麥克風|回音|降噪" >> $R; log | tail -n +$((MARK+1)) | grep -q "麥克風打不開" && fail "真的麥克風打不開" || pass "真的麥克風打得開"; app --es cmd stop --ez bg true; sleep 2; app --ez realmic false --ez bg true; rm -f hold
adb shell svc wifi disable; adb shell svc data disable; sleep 6; home; sleep 1; mark; tap $BALL; wait_ "沒有網路" 8 && pass "沒網路會說" || fail "沒網路沒說"; shot 17-沒網路 1; tap 800 440; wait_ "KEY_TYPE=10040" 12 && pass "沒網路時按「回家」可以" || fail "沒網路時按回家不行"
adb shell svc wifi enable; adb shell svc data enable; sleep 14
hm() { say "  預設桌面[$1]：$(adb shell cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1)"; }; hm 還原網路後; adb logcat -d | grep -iE "preferred act|PACKAGE_(ADDED|REPLACED|CHANGED|REMOVED)|Result set changed|dropping" | tail -12 | cut -c1-230 >> $R
home; sleep 2; adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 2; adb shell am force-stop $X; mark; home; wait_ "圓球出來了" 10 && pass "小寶被關掉後，回桌面會自動出來" || fail "小寶沒有自己回來"
adb shell input swipe 1208 330 200 500 600; sleep 2; echo "拖過去：$(ballwin)" >> $R; ballwin | grep -q "\[6," && pass "拖到左邊會貼邊" || fail "拖不動"; adb shell input swipe 72 500 1200 330 600; sleep 1
adb shell input swipe $BALL $BALL 1200; sleep 3; adb shell dumpsys window | grep mCurrentFocus | grep -q xiaobao && pass "長按開設定" || fail "長按沒開設定"
adb shell dumpsys meminfo $X | grep -E "TOTAL" | head -1 >> $R; adb shell top -n 1 -b | grep -E "xiaobao|carhome" >> $R

say "== 11 正式版"
adb uninstall $X >/dev/null; adb install apks/xiaobao.apk | grep -q Success && pass "正式版裝得起來" || fail "正式版裝不起來"
adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 2; home; sleep 6; [ -n "$(ballwin)" ] && pass "裝好後回桌面圓球就在，不用另外授權" || fail "正式版圓球沒出來"; mark; tap $BALL; wait_ "沒有金鑰" 8 && pass "沒金鑰會提醒" || fail "沒金鑰沒提醒"; shot 18-沒有金鑰 1
printf '我的金鑰：AIzaSyTEST00000000000000000000000000000' | iconv -t UTF-16 > "金鑰.txt"; adb push 金鑰.txt /data/local/tmp/k.txt; adb shell "cp /data/local/tmp/k.txt /mnt/media_rw/$UUID/gemini.txt"; sleep 8
mark; adb shell am start -n $X/app.xiaobao.MainActivity >/dev/null; wait_ "讀到金鑰" 12 && pass "從 USB 讀到金鑰" || fail "USB 的金鑰讀不到"; shot 19-讀到金鑰 2
adb shell am start -n $X/app.xiaobao.MainActivity --es tool car_clock --es args "'{}'" >/dev/null; sleep 2; log | grep "TOOL car_clock" | tail -1 | grep -q "正式" ; home; sleep 1; mark; tap $BALL; wait_ "對話中止" 25; log | grep "對話中止" | tail -1 >> $R; log | grep -q "金鑰不對" && pass "金鑰錯了會說清楚（真的連 Google）" || fail "金鑰錯了沒說"; shot 20-金鑰不對 1

g() { adb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND -p $H --ei KEY_TYPE 10001 --es CUR_ROAD_NAME 北新路三段 --es NEXT_ROAD_NAME 中興路二段 --ei ICON 2 --ei SEG_REMAIN_DIS 350 --ei ROUTE_REMAIN_DIS 8200 --ei ROUTE_REMAIN_TIME 960 --ei CUR_SPEED 45 --ei TYPE 0 >/dev/null; }
home; sleep 2; g; sleep 2; g; shot 40-導航大卡 1
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c "archiekuo" $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"
say "通過 $(grep -c 通過 $R) 項，失敗 $(grep -c "××" $R) 項"
true

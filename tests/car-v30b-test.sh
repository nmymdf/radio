#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，耐用與出狀況測試 — 作者：ArchieKUO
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

say "== 準備"
for a in radio carhome xiaobao-test; do adb install -r -g apks/$a.apk | tail -1; done
for a in apks/stub-*.apk; do adb install -r $a 2>&1 | tail -1; done
adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
UUID=$(adb shell sm list-volumes public | tr -d '\r' | awk '{print $3}' | head -1)
# 1750 首歌：每首都是真的 mp3，歌手 25 位、每位 70 首
mk one.mp3 300 "" ""; adb push one.mp3 /data/local/tmp/one.mp3 >/dev/null; mk u.mp3 440 "" ""; adb push u.mp3 /data/local/tmp/u.mp3 >/dev/null
adb shell 'cd /data/media/0/Music; for a in $(seq 1 25); do mkdir -p 歌手$a; for b in $(seq 1 70); do cp /data/local/tmp/one.mp3 "歌手$a/歌手$a - 第${a}張第${b}首.mp3"; done; done; cp /data/local/tmp/one.mp3 "歌手7/鄧麗君 - 月亮代表我的心.mp3"; chown -R media_rw:media_rw /data/media/0/Music; ls -R | grep -c mp3; df /data | tail -1' | tee -a $R
adb shell "mkdir -p /mnt/media_rw/$UUID/我的音樂; cp /data/local/tmp/u.mp3 /mnt/media_rw/$UUID/我的音樂/USB裡的歌.mp3"
listen; python3 xiaobao-car/ci/mock.py > $OUT/gemini.txt 2>&1 & MOCK=$!
adb logcat -c; home; sleep 8; app --es ws ws://10.0.2.2:8765 --es key TESTKEY12345678901234567890 --ez bg true; home; sleep 5

say "== A 1750 首歌"
T0=$(date +%s); T=60 t "第一次找歌（要先整理）" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放《.*月亮代表我的心"; say "  花了 $(( $(date +%s) - T0 )) 秒"; plays "真的在播" $H 3
T0=$(date +%s); T=30 t "第二次找歌" car_play_song '{"title":"第13張第52首","artist":""}' "第13張第52首"; say "  花了 $(( $(date +%s) - T0 )) 秒（含測試等待約 2 秒）"
t "一位歌手 70 首" car_play_song '{"title":"","artist":"歌手19"}' "共找到 70 首"
t "下一首" car_music '{"action":"next"}' "好了"; sleep 2; is "還是同一位歌手" "歌手19"
sleep 60; adb shell top -n 1 -b | grep -E "xiaobao|carhome" >> $R; T=30 t "背景讀歌曲資料時照樣能用" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; home; shot 01-很多歌 2

say "== B 歌放到一半拔 USB"
VOL=$(adb shell sm list-volumes public | awk '{print $1}' | tr -d '\r' | head -1)
t "放 USB 的歌" car_play_song '{"title":"USB裡的歌","artist":""}' "USB裡的歌"; plays "在播" $H 3; adb shell sm unmount $VOL; sleep 8
T=30 t "拔掉後改放車機裡的歌" car_play_song '{"title":"第3張第9首","artist":""}' "第3張第9首"; plays "在播" $H 3; adb shell sm mount $VOL; sleep 6; T=40 t "插回來又能放" car_play_song '{"title":"USB裡的歌","artist":""}' "正在放《USB裡的歌"; plays "在播" $H 3

say "== C 聽收音機時說話"
T=40 t "聽 ICRT" car_radio '{"station":"ICRT"}' "ICRT"; plays "收音機在播" com.archiekuo.radio 3
home; sleep 1; mark; touch hold; tap $BALL; wait_ "開始聽" 8; sleep 2; plays "說話時收音機讓開" com.archiekuo.radio 2; rm hold; app --es cmd stop --ez bg true; sleep 1; plays "說完收音機接回來" com.archiekuo.radio 3

say "== D 聊到一半斷線"
t "先放歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; home; sleep 1; mark; touch hold; tap $BALL; wait_ "連線成功" 10; sleep 1; kill -9 $MOCK; wait_ "對話中止" 40 && pass "斷線會說清楚：$(log | grep 對話中止 | tail -1 | sed 's/.*對話中止：//')" || fail "斷線沒有反應"; shot 02-聊到一半斷線 1; plays "歌接回來" $H 3; sleep 9
rm -f hold; python3 xiaobao-car/ci/mock.py >> $OUT/gemini.txt 2>&1 & sleep 3
mark; dlg '{"heard":"換成大時鐘","calls":[["car_clock",{"mode":"clock"}]]}'; tap $BALL; wait_ "→ true 換成大時鐘了" 20 && pass "網路回來後馬上能用" || fail "網路回來後不能用"; app --es cmd stop --ez bg true; sleep 2

say "== E 一直亂按圓球、連續聊 20 次"
home; sleep 1; touch hold; for i in $(seq 15); do tap $BALL; tap 100 640; done; sleep 3; app --es cmd stop --ez bg true; sleep 3; rm -f hold; [ -n "$(ballwin)" ] && pass "亂按 30 下後圓球還在" || fail "亂按後圓球不見"
home; sleep 1; M1=$(adb shell dumpsys meminfo $X | grep TOTAL | head -1 | awk '{print $2}'); K=0
for i in $(seq 20); do mark; dlg '{"heard":"換一下","calls":[["car_clock",{"mode":"compass"}],["end_conversation",{}]],"say":"掰掰"}'; tap $BALL; wait_ "做好了" 25 && K=$((K+1)); sleep 2; done
M2=$(adb shell dumpsys meminfo $X | grep TOTAL | head -1 | awk '{print $2}'); say "  記憶體：聊之前 $M1 KB，聊 20 次後 $M2 KB"; [ $K = 20 ] && pass "20 次都成功" || fail "20 次只成功 $K 次"; [ $((M2 - M1)) -lt 20000 ] && pass "記憶體沒有一直變多" || fail "記憶體一直變多"

say "== F 換聲音、讀網頁"
mark; touch voice; tap $BALL; wait_ "換聲音" 20 && pass "用說的換聲音" || fail "換聲音不行"; sleep 6; app --es cmd stop --ez bg true; sleep 2; rm -f voice
T=40 t "讀網頁內容" read_page '{"url":"https://zh.wikipedia.org/wiki/%E9%84%A7%E9%BA%97%E5%90%9B"}' "內容"; T=40 t "匯率" get_price '{"symbol":"TWD=X"}' "價格"

say "== G 設定頁的按鈕"
app; sleep 3; V1=$(adb shell cat /data/data/$X/shared_prefs/x.xml | grep -o 'voice13">[^<]*'); tapText 換一種; sleep 2; V2=$(adb shell cat /data/data/$X/shared_prefs/x.xml | grep -o 'voice13">[^<]*'); [ "$V1" != "$V2" ] && pass "換一種聲音 $V2" || fail "換一種沒反應"
adb shell input swipe 600 600 600 150 500; sleep 1; shot 03-設定頁下半 1; tapText 修改; sleep 2; adb shell input keyevent KEYCODE_MOVE_END; for i in 1 2 3 4; do adb shell input keyevent 67; done; adb shell input text Taipei; sleep 1; shot 04-改地方 1; tapText 確定; sleep 2; adb shell cat /data/data/$X/shared_prefs/x.xml | grep -q "Taipei" && pass "改住的地方" || fail "改住的地方不行"
adb shell input swipe 600 600 600 150 500; sleep 1; tapText 輸入; sleep 2; adb shell input text AIzaMANUAL000000000000000000000000000000; tapText 確定; sleep 2; adb shell cat /data/data/$X/shared_prefs/x.xml | grep -q "AIzaMANUAL" && pass "手動輸入金鑰" || fail "手動輸入金鑰不行"
adb shell input swipe 600 600 600 100 300; adb shell input swipe 600 600 600 100 300; sleep 1; tapText 關閉; sleep 3; [ -z "$(ballwin)" ] && pass "關閉小寶，圓球收起來" || fail "關不掉"; adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 2; home; sleep 4; [ -z "$(ballwin)" ] && pass "關掉後回桌面不會自己跑出來" || fail "關掉又自己跑出來"
app; sleep 4; [ -n "$(ballwin)" ] && pass "再打開小寶就回來" || fail "再打開沒回來"

say "== H 別種螢幕大小"
app --es key TESTKEY12345678901234567890 --ez bg true; adb shell am force-stop $X; adb shell wm size 1024x600; adb shell wm density 140; sleep 5; home; sleep 8; shot 05-1024x600待機 1; echo "圓球 $(ballwin)" >> $R; mark; dlg '{"heard":"附近的便利商店","calls":[["car_navigate",{"query":"7-ELEVEN","near":true}]],"say":"找到三家，一號最近，要去第幾個？"}'
C=$(ballwin | sed 's/[^0-9]/ /g' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'); tap $C; wait_ "找「7-ELEVEN」" 40 && pass "1024×600 可以用" || fail "1024×600 按不到"; sleep 4; shot 06-1024x600大卡 1; app --es cmd stop --ez bg true; sleep 1; app; shot 07-1024x600設定頁 3
adb shell wm size 1920x1080; adb shell wm density 240; adb shell am force-stop $X; sleep 4; home; sleep 8; shot 08-1920x1080待機 1; adb shell wm size reset; adb shell wm density reset; sleep 5

say "== I 熄火再發動（真的重開機）"
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt
adb reboot; sleep 25; adb wait-for-device; for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 30; adb root; sleep 3; adb wait-for-device
[ -n "$(ballwin)" ] && pass "重開機後圓球自己出來" || fail "重開機後沒有圓球"; shot 09-重開機後 1; adb logcat -d -b crash >> $OUT/crash.txt; log >> $OUT/log.txt
N=$(grep -c "archiekuo" $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

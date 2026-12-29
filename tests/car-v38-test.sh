#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，v3.8 小車 — 作者：ArchieKUO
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

top_() { adb shell dumpsys activity activities | grep -m1 -E "mResumedActivity|topResumedActivity"; }

pref() { adb shell cat /data/data/$X/shared_prefs/x.xml; }
hear() { app --es wav /data/local/tmp/$1.wav --ez bg true; }
idle() { app --es cmd stop --ez bg true; sleep 4; home; sleep 2; }
gem() { grep -aE "$1" $OUT/gemini.txt | tail -1 | cut -c1-260; }
say "== 準備"
for a in radio carhome xiaobao-test; do adb install -r -g apks/$a.apk | tail -1; done; for a in apks/stub-*.apk; do adb install -r $a 2>&1 | tail -1; done
adb shell pm uninstall --user 0 com.google.android.youtube
adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
mk a.mp3 300 月亮代表我的心 鄧麗君; adb push a.mp3 /sdcard/Music/a.mp3; mk b.mp3 330 小城故事 鄧麗君; adb push b.mp3 /sdcard/Music/b.mp3; for f in a b; do adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Music/$f.mp3" >/dev/null; done
for f in xb bb xbgo xbcar talk; do adb push tests/$f.wav /data/local/tmp/$f.wav >/dev/null; done; adb shell chmod 666 /data/local/tmp/*.wav
listen; PYTHONUNBUFFERED=1 python3 xiaobao-car/ci/mock.py > $OUT/gemini.txt 2>&1 & MOCK=$!
adb logcat -c; home; sleep 10; app --es ws ws://10.0.2.2:8765 --es key TESTKEY12345678901234567890 --ez bg true; home; sleep 20


top() { adb shell input swipe 600 250 600 680 120; adb shell input swipe 600 250 600 680 120; sleep 2; }
row() { top; for i in 1 2 3 4 5 6 7 8; do P=$(findText "$1"); Y=$(echo $P | awk '{print $2}'); [ -n "$Y" ] && [ "$Y" -gt 170 ] && [ "$Y" -lt 660 ] && { tap 1115 $((Y+15)); sleep 2; return 0; }; adb shell input swipe 600 560 600 380 500; sleep 1; done; fail "找不到「$1」"; return 1; }
br() { app --es broken "$1" --ez bg true; adb shell am startservice -n $X/app.xiaobao.CarService -a ear >/dev/null; home; }
own() { adb shell "f=/data/data/$X/shared_prefs/x.xml; chown \$(stat -c %u:%g /data/data/$X) \$f; chmod 660 \$f; restorecon \$f"; }
fresh() { app --es cmd stop --ez bg true; sleep 1; adb shell am force-stop $X; adb shell "sed -i -E '/micKind|micOk|micWords|falseWake|boost|loading/d' /data/data/$X/shared_prefs/x.xml"; own; home; sleep 6; }
do_() { mark; dlg '{"heard":"換成指南針","calls":[["car_clock",{"mode":"compass"}],["end_conversation",{}]],"say":"好"}'; }
say "Android $(adb shell getprop ro.build.version.release)"

say "== 一 自動認車，並且不受 v3.5 之後留下的設定影響"
log | grep -q "這台車：小車" && pass "Android 9 認成小車" || { fail "認錯車"; log | head -4 >> $R; }
app --es cmd stop --ez bg true; sleep 1; adb shell am force-stop $X; adb shell "sed -i -E '/micKind|micOk|micWords|falseWake|boost|loading|v38|sens/d; s#</map>#<int name=\"micKind\" value=\"4\" /><float name=\"boost\" value=\"4.0\" /><string name=\"sens\">low</string></map>#' /data/data/$X/shared_prefs/x.xml"; own; mark; home; sleep 8
wait_ "恢復成 v3.3" 5; pref | grep -q 'sens">high' && pass "靈敏度調回高" || { fail "靈敏度沒調回"; pref >> $R; }
do_; tap $BALL; wait_ "true 換成指南針" 20 && pass "按圓球做事" || fail "按圓球沒做事"; sleep 7
mark; dlg '{"heard":"換成指南針","calls":[["car_clock",{"mode":"compass"}]],"say":"好"}'; hear xb; wait_ "聽到「小寶小寶」" 14 && pass "叫得醒" || fail "叫不醒"; wait_ "car_clock" 20 && pass "叫名字後做事" || fail "叫名字後沒做事"; app --es cmd stop --ez bg true; sleep 6
say "== 二 連續聊天"
home; sleep 2; mark; dlg '{"heard":"今天天氣好嗎","say":"很好，適合出門。","sec":2}'; tap $BALL; wait_ "說完了，接著聽" 25 || fail "第 1 句沒答"
for r in 2 3 4 5 6 7 8; do mark; app --es wav /data/local/tmp/talk.wav --ez bg true; home; sleep 2; dlg "{\"heard\":\"再說一件事 $r\",\"say\":\"第 $r 件事，天空很藍。\",\"sec\":2}"; wait_ "說完了，接著聽" 25 || { fail "第 $r 句沒答"; log | tail -8 >> $R; break; }; done; [ $r = 8 ] && pass "連聊八句都有回答，沒有自己走"
mark; dlg '{"heard":"ありがとうございます","say":"您說什麼？我沒聽清楚。","sec":2}'; wait_ "說完了，接著聽" 25 && pass "聽寫成外國字也照樣回答（v3.3 的做法）" || fail "外國字就不回答"; app --es cmd stop --ez bg true; sleep 6
grep SETUP $OUT/gemini.txt | tail -1 | grep -q ignore_noise && fail "小車還有雜音判斷" || pass "小車沒有雜音判斷"
say "== 三 不亂換收音方式"
app --es quiet 1 --ez bg true; home; mark; sleep 40; br "0z"; sleep 12; touch hold; tap $BALL; sleep 14; rm -f hold; app --es cmd stop --ez bg true; br ""; sleep 6
log | grep -q "收音方式換成\|下次換\|下次放大" && { fail "換了收音方式"; log | grep "換" >> $R; } || pass "安靜很久、沒聲音，都不換"
pref | grep -q 'micKind" value="4"' && pass "大車的設定原封不動" || fail "動到大車的設定"
br "0b"; sleep 1; mark; tap $BALL; wait_ "麥克風中斷，重新打開" 10 && pass "中斷了重開同一種" || fail "中斷沒重開"; wait_ "麥克風沒有聲音" 25 && pass "一直不行會說" || fail "一直不行沒說"; br ""; sleep 9; do_; tap $BALL; wait_ "true 換成指南針" 20 && pass "麥克風好了就能用" || fail "麥克風好了不能用"; sleep 7
say "== 四 手動換車"
app; sleep 3; row "這台車"; sleep 1; shot 01-換成大車 0; pref | grep -q '"car">big' && pass "按一下換成大車" || fail "換不成大車"; home; sleep 4; do_; tap $BALL; wait_ "true 換成指南針" 20; grep SETUP $OUT/gemini.txt | tail -1 | grep -q ignore_noise && pass "大車才有雜音判斷" || fail "大車沒有雜音判斷"; sleep 7
app; sleep 3; row "這台車"; sleep 1; shot 02-換回小車 0; pref | grep -q '"car">small' && pass "再按一下換回小車" || fail "換不回小車"; row "測試麥克風"; app --es wav /data/local/tmp/talk.wav; wait_ "可以跟小寶說話了|請拍" 90 && pass "小車的麥克風測試跑得完" || fail "小車測試跑不完"; sleep 1; shot 03-小車測試 0; pref | grep -q 'smallKind" value="1"' && fail "沒聽懂卻換了收音" || pass "沒聽懂就維持 v3.3 的收音"; tapText 回設定; home; sleep 2
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"; log | grep -q "卡住了，重新開始" && fail "有卡住過" || pass "從頭到尾沒卡住"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

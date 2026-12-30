#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，v3.2 叫名字、中英文測試 — 作者：ArchieKUO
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

say "== A 叫名字"
log | grep -E "認名字|等名字" | head -3 >> $R; log | grep -q "開始等名字" && pass "開機後就在等名字" || fail "沒有在等名字"
t "先放歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; home; plays "等名字時歌照放" $H 3
mark; dlg '{"heard":"換成指南針","calls":[["car_clock",{"mode":"compass"}]]}'; hear xb; wait_ "聽到「小寶小寶」" 12 && pass "叫「小寶小寶」有反應" || fail "叫小寶沒反應"; wait_ "→ true" 15 && pass "接著就做事" || fail "沒做事"; shot 01-叫小寶 0; wait_ "音樂可以回來了" 20; plays "歌接回來" $H 3; wait_ "開始等名字" 10 && pass "做完又回去等名字" || fail "沒有回去等名字"
gem "SETUP" | grep -q ENGLISH && fail "小寶變成英文" || pass "小寶是中文"
mark; dlg '{"heard":"今天晚上吃什麼","say":"新店有很多小吃。"}'; hear xbgo; wait_ "聽到「小寶小寶」" 12; wait_ "說完：" 20 && pass "一口氣說完也行" || fail "一口氣說完不行"; idle; touch hold; mark; hear xbgo; wait_ "聽到「小寶小寶」" 12; sleep 11; F=$(gem "FRAMES 100"); say "  $F"; [ "$(echo "$F" | awk '{print $4}')" -gt 8 ] && pass "名字後面接著說的話有送出去" || fail "接著說的話掉了"; rm -f hold; idle
mark; hear xbcar; wait_ "聽到「小寶小寶」" 14 && pass "有車子聲音時叫得醒" || fail "有車子聲音時叫不醒"; idle
mark; hear talk; wait_ "聽到「" 28 && fail "別人聊天就自己醒來" || pass "別人聊天 25 秒，沒有自己醒來"
mark; touch hold; tap $BALL; wait_ "開始聽" 8 && pass "按圓球照樣可以" || fail "按圓球不行"; rm -f hold; idle

say "== B Hi BoBo 和中英文自動換"
mark; dlg '{"heard":"What is the weather today","say":"Fourteen degrees and drizzling."}'; hear bb; wait_ "聽到「Hi BoBo」" 12 && pass "叫「Hi BoBo」有反應" || fail "叫 BoBo 沒反應"; sleep 5; gem SETUP | grep -q "ENGLISH.*Aoede" && pass "BoBo 用英文和英文聲音" || fail "BoBo 不是英文：$(gem SETUP)"; shot 02-BoBo 0; log | tail -n +$MARK | grep -q "換小寶\|換 BoBo" && fail "同一種語言卻換人" || pass "說英文時不會亂換"
sleep 3; mark; dlg '{"heard":"現在外面幾度","say":"x"}'; wait_ "換小寶接" 15 && pass "改說中文，換小寶" || fail "改說中文沒有換"; sleep 6; gem SETUP | grep -q ENGLISH && fail "換了還是英文" || pass "換成中文聲音 $(gem SETUP | grep -o "voiceName[^}]*")"; tac $OUT/gemini.txt | sed "/SETUP/q" | grep -E "HEARD loud" | tail -1 | tee -a $R | awk '{exit !($3>=8)}' && pass "剛才那句有接到，不用重說" || fail "剛才那句掉了"; shot 03-換回中文 0
mark; dlg '{"heard":"Please tell me about the news","say":"x"}'; wait_ "換 BoBo 接" 20 && pass "又改說英文，換 BoBo" || fail "沒有換回 BoBo"; sleep 4; idle
mark; dlg '{"heard":"Take me home please","calls":[["car_nav",{"action":"home"}]]}'; tap $BALL; wait_ "換 BoBo 接" 20 && pass "按圓球後直接講英文，換 BoBo" || fail "按圓球講英文沒有換"; sleep 2; N=$(log | tail -n +$MARK | grep -c "CarHomeCmd.*nav "); [ "$N" = 0 ] && pass "換人時事情不會做兩次" || fail "換人前已經做了 $N 次"; sleep 6; idle
mark; dlg '{"heard":"播放 Hotel California","say":"好"}'; tap $BALL; wait_ "說完：" 15; log | tail -n +$MARK | grep -q "換 BoBo" && fail "夾英文歌名就換人" || pass "夾英文歌名不會換人"; idle
mark; dlg '{"heard":"OK","say":"嗯"}'; tap $BALL; wait_ "說完：" 15; log | tail -n +$MARK | grep -q "換 BoBo" && fail "只說 OK 就換人" || pass "只說 OK 不會換人"; idle

say "== C 小寶自己的音量"
V0=$(adb shell dumpsys audio | grep -A3 "STREAM_MUSIC" | grep -m1 -i "current\|streamVolume")
for a in up up up; do t "小寶大聲一點" say_volume '{"action":"up"}' "調好了|已經最大"; done; pref | grep -q 'say" value="6"' && pass "調到第 6 格" || fail "音量：$(pref | grep say)"
t "小聲一點" say_volume '{"action":"down"}' "調好了"; t "原來的聲音" say_volume '{"action":"normal"}' "調好了"; pref | grep -q 'say" value="4"' && pass "回到原來" || fail "沒回到原來"
[ "$V0" = "$(adb shell dumpsys audio | grep -A3 "STREAM_MUSIC" | grep -m1 -i "current\|streamVolume")" ] && pass "車機音量沒有動" || fail "動到車機音量"
t "整台大聲一點" car_volume '{"action":"up"}' "音量|旋鈕"

say "== D 別人要用麥克風"
mark; adb shell am broadcast -a com.archiekuo.xiaobao.HUSH -n $X/app.xiaobao.WakeReceiver >/dev/null; wait_ "麥克風先讓出來" 6 && pass "車機桌面要語音輸入時會讓開" || fail "沒有讓開"; mark; adb shell am broadcast -a com.archiekuo.xiaobao.WAKE -n $X/app.xiaobao.WakeReceiver >/dev/null; wait_ "開始等名字" 8 && pass "用完就回來" || fail "沒有回來"
mark; adb shell service call audio 0 >/dev/null 2>&1; adb emu gsm call 0912345678 >/dev/null; sleep 3; wait_ "麥克風先讓出來" 8 && pass "來電時讓開" || fail "來電時沒有讓開（$(adb shell dumpsys audio | grep -m1 -i 'mode')）"; adb emu gsm cancel 0912345678 >/dev/null; mark; wait_ "開始等名字" 12 && pass "掛掉後回來" || fail "掛掉後沒回來"; home; sleep 3

say "== E 設定頁"
top() { adb shell input swipe 600 250 600 680 120; adb shell input swipe 600 250 600 680 120; sleep 2; }
# 捲到看得見再按；$2 是同一行的標題時，按那一行右邊的按鈕
row() { top; for i in 1 2 3 4 5 6 7 8; do P=$(findText "$1"); Y=$(echo $P | awk '{print $2}'); [ -n "$Y" ] && [ "$Y" -gt 170 ] && [ "$Y" -lt 660 ] && { tap 1115 $((Y+15)); sleep 2; return 0; }; adb shell input swipe 600 560 600 380 500; sleep 1; done; fail "找不到「$1」"; return 1; }
app; sleep 4; row 說話的聲音; shot 05-挑聲音 1; tapText "溫暖"; sleep 2; pref | grep -q Sulafat && pass "小寶換成溫暖" || fail "挑聲音沒存"; tapText "BoBo（英文）"; sleep 1; tapText "年輕"; sleep 2; pref | grep -q 'voiceEn">Leda' && pass "BoBo 另外選" || fail "BoBo 沒存"; shot 06-挑BoBo 1; tapText 回設定; sleep 1
row "叫名字後說「我在」"; pref | grep -q 'greet" value="false"' && pass "「我在」關掉" || fail "「我在」沒關"; row "叫名字後說「我在」"; pref | grep -q 'greet" value="true"' && pass "「我在」又打開" || fail "「我在」沒打開"
row "聊天時等多久才離開"; pref | grep -q 'stay" value="30"' && pass "等多久換成 30 秒" || fail "等多久沒存"; row "聊天時等多久才離開"; shot 06b-等多久 0; echo "  按 $P" >> $R; pref | grep -q 'stay" value="8"' && pass "再換成 8 秒" || fail "8 秒沒存"
row "自動略過 YouTube 廣告"; adb shell dumpsys activity activities | grep -m1 mResumedActivity | grep -qi accessibility && pass "帶他到協助工具" || fail "沒有打開協助工具"; pref | grep -q 'skipAds" value="true"' && pass "略過廣告記住了" || fail "略過廣告沒存"; shot 08-協助工具 1; app; sleep 3
row "叫名字就會聽"; shot 07b-按了之後 0; pref | grep -q 'ear" value="false"' && pass "開關關掉" || fail "開關沒關"; shot 07-關掉的設定 1; home; sleep 2; mark; hear xb; wait_ "聽到「" 8 && fail "關掉還在聽" || pass "關掉後叫名字不理"
mark; touch hold; tap $BALL; wait_ "開始聽" 8 && pass "關掉後按圓球照樣可以" || fail "按圓球不行"; rm -f hold; idle
app; sleep 3; row "叫名字就會聽"; pref | grep -q 'ear" value="true"' && pass "再打開" || fail "沒再打開"; home; sleep 6; idle; mark; hear xb; wait_ "聽到「小寶小寶」" 12 && pass "再打開又聽得到" || fail "再打開沒反應"; idle

say "== F 連續叫 10 次、耗電"
M1=$(adb shell dumpsys meminfo $X | grep TOTAL | head -1 | awk '{print $2}'); K=0; for i in $(seq 10); do mark; dlg '{"heard":"換一下","calls":[["car_clock",{"mode":"clock"}],["end_conversation",{}]],"say":"掰掰"}'; hear xb; wait_ "聽到「小寶小寶」" 12 && K=$((K+1)); wait_ "開始等名字" 25; done; M2=$(adb shell dumpsys meminfo $X | grep TOTAL | head -1 | awk '{print $2}'); say "  記憶體 $M1 → $M2 KB"; [ $K = 10 ] && pass "10 次都有反應" || fail "10 次只有 $K 次"; [ $((M2-M1)) -lt 25000 ] && pass "記憶體沒有一直變多" || fail "記憶體變多"
sleep 20; adb shell top -n 1 -b | grep xiaobao >> $R; log | grep "的時間" | tail -2 >> $R
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt
say "== G 重開機"; adb reboot; sleep 25; adb wait-for-device; for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 35; adb root; sleep 3; adb wait-for-device; home; sleep 3; mark; hear xb; wait_ "聽到「小寶小寶」" 20 && pass "重開機後叫名字有反應" || fail "重開機後沒反應"; adb logcat -d -b crash >> $OUT/crash.txt; log >> $OUT/log.txt
N=$(grep -c "archiekuo" $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，v3.5 麥克風測試 — 作者：ArchieKUO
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
say "== A 第 1 種收音完全卡住（您那台最可能的情形）"
fresh; br "0b"; mark; sleep 5; log | tail -n +$MARK | grep -q "收音方式換成「一般」" && pass "等名字時自己換下一種" || log | tail -6 >> $R
do_; hear xb; wait_ "聽到「小寶小寶」" 12 && pass "換了以後叫得醒" || fail "叫不醒"; wait_ "true 換成指南針" 20 && pass "也會做事" || fail "沒做事"; sleep 3
fresh; br "0b"; sleep 1; do_; T0=$(date +%s); tap $BALL; wait_ "true 換成指南針" 25 && pass "按圓球：$(( $(date +%s) - T0 )) 秒內做好" || { fail "按圓球沒用"; log | tail -8 >> $R; }; sleep 3
say "== B 第 1 種只有安靜、第 2 種打不開"
fresh; br "0z,1x"; do_; tap $BALL; wait_ "收音方式換成「通話」" 10 && pass "跳到第 3 種" || fail "沒有跳"; wait_ "true 換成指南針" 20 && pass "會做事" || fail "沒做事"; sleep 3; adb shell cat /data/data/$X/shared_prefs/x.xml | grep -q 'micKind" value="2"' && pass "記住第 3 種" || fail "沒記住"
adb shell am force-stop $X; home; sleep 6; mark; br "0z,1x"; do_; tap $BALL; wait_ "true 換成指南針" 15; log | tail -n +$MARK | grep -q "收音方式換成" && fail "下次又重找" || pass "下次直接用記住的"; sleep 3
say "== C 每一種都不行"
fresh; br "0b,1b,2b,3b,4b,5b,6b,7b,8b"; sleep 1; mark; T0=$(date +%s); tap $BALL; wait_ "麥克風沒有聲音" 30 && pass "$(( $(date +%s) - T0 )) 秒後說清楚" || fail "沒有說"; sleep 1; shot 01-麥克風沒有聲音 0
app; sleep 3; row "叫名字後說「我在」"; adb shell cat /data/data/$X/shared_prefs/x.xml | grep -q 'greet" value="false"' && pass "設定頁照樣能按" || fail "設定按不動"; row "叫名字後說「我在」"
mark; home; sleep 1; tap $BALL; wait_ "開始聽" 8 && pass "再按圓球還是有反應" || fail "卡住了"; app --es broken "" --ez bg true; home; sleep 14; do_; tap $BALL; wait_ "true 換成指南針" 25 && pass "麥克風好了就能用" || fail "好了還是不能用"; sleep 3
say "== D 測試麥克風"
fresh; br "0z,1b"; mark; echo '["嗯哼", "一二", "1, 2, 3, 4, 5"]' > heards.json; app; sleep 3; row "測試麥克風"; app --es wav /data/local/tmp/talk.wav; sleep 3; shot 02-測試中 0; wait_ "這是小寶聽到的聲音" 70 && pass "播給他聽" || fail "沒有播"; wait_ "可以跟小寶說話了" 20 && pass "Gemini 聽得懂才算通過" || { fail "測試沒完成"; log | tail -12 >> $R; }; sleep 1; shot 03-測好了 0
pref | grep -q 'micKind" value="4"' && pass "跳過聽不懂的，挑到第 5 種" || { fail "挑錯"; log | grep "收音方式" | tail -14 >> $R; }; tapText 回設定; sleep 1; shot 04-設定 0; home; sleep 5; do_; tap $BALL; wait_ "true 換成指南針" 20 && pass "測完就能用" || fail "測完不能用"; sleep 3
rm -f heards.json; echo '["","","","","","","","",""]' > heards.json; br ""; mark; app; sleep 3; row "測試麥克風"; app --es wav /data/local/tmp/talk.wav; wait_ "聽不清楚，請拍" 150 && pass "有聲音但都聽不懂時會說" || fail "都聽不懂時沒說"; sleep 1; shot 05-聽不懂 0; tapText 回設定; rm -f heards.json
br "0b,1z,2x,3z,4b,5x,6z,7b,8z"; app; sleep 3; row "測試麥克風"; wait_ "請拍這一頁" 60 && pass "全部不行時會說" || fail "全部不行時沒說"; sleep 1; shot 05b-都不行 0; tapText 回設定
say "== D2 有聲音但聽不懂、自己醒來"
fresh; br ""; touch hold; mark; app --es wav /data/local/tmp/talk.wav --ez bg true; home; tap $BALL; wait_ "聽不懂.*下次換「一般」" 60 && pass "聽不懂就換收音方式" || { fail "沒有換"; log | tail -6 | cut -c1-200 >> $R; }
rm -f hold; W() { sleep 3; mark; dlg "$1"; hear xb; wait_ "聽到「" 14 || fail "沒叫醒"; wait_ "音樂可以回來了" 40; }
NZ='{"heard":"","calls":[["ignore_noise",{}]],"say":"您說什麼"}'; JP='{"heard":"ありがとうございます","say":"亂講話"}'
W "$NZ"; log | tail -n +$MARK | grep -q "只有雜音，收起來" && pass "只有雜音：不出聲、自己收起來" || { fail "雜音沒收"; log | tail -8 >> $R; }
W "$JP"; log | tail -n +$MARK | grep -q "聽成外國字" && pass "雜音聽成外國字：不回答" || { fail "外國字沒擋"; log | tail -8 >> $R; }; sleep 1; log | grep -q "靈敏度降到中" && pass "醒來兩次：降到中" || fail "沒降到中"
W "$NZ"; W "$NZ"; sleep 1; log | grep -q "靈敏度降到低" && pass "再兩次：降到低" || fail "沒降到低"
W "$NZ"; W "$NZ"; sleep 1; shot 07-關掉 0; pref | grep -q 'ear" value="false"' && pass "再兩次：關掉叫名字" || fail "沒關"; mark; hear xb; wait_ "聽到「" 8 && fail "關了還會醒" || pass "關了就不再醒來"
rm -f hold; sleep 3; do_; tap $BALL; wait_ "true 換成指南針" 20 && pass "按圓球照樣能用" || fail "按圓球不能用"; sleep 4; adb shell "am force-stop $X; sed -i -E 's/>(mid|low)</>high</; /name=.ear. /d' /data/data/$X/shared_prefs/x.xml"; own
say "== E 聲音太小"
fresh; br ""; mark; echo '["一二三四五"]' > heards.json; app --es quiet 0.02; sleep 2; row "測試麥克風"; app --es wav /data/local/tmp/talk.wav; wait_ "可以跟小寶說話了" 60; adb shell cat /data/data/$X/shared_prefs/x.xml | grep boost | tee -a $R | grep -q boost && pass "會自動放大" || fail "沒放大"; tapText 回設定; home; sleep 6; mark; hear xb; wait_ "聽到「小寶小寶」" 12 && pass "很小聲也叫得醒" || fail "很小聲叫不醒"; idle; app --es quiet 1 --ez bg true
say "== E2 很慢的車機"
fresh; br ""; app --es slow 150 --ez bg true; home; mark; app --es wav /data/local/tmp/talk.wav --ez bg true; home; wait_ "跟不上叫名字" 30 && pass "太慢就先休息" || { fail "沒停用"; log | tail -5 >> $R; }; app; sleep 3; shot 06-太慢 0; home; sleep 6; do_; tap $BALL; wait_ "true 換成指南針" 20 && pass "按圓球照樣能用" || fail "按圓球不能用"
sleep 6; app --es slow 0 --ez bg true; home; mark; sleep 22; hear xb; wait_ "聽到「小寶小寶」" 12 && pass "車機不忙了，叫名字自己恢復" || { fail "叫名字沒有恢復"; log | tail -8 >> $R; }; app --es cmd stop --ez bg true; sleep 5
mark; dlg '{"heard":"播放羊毛衫","say":"好"}'; home; sleep 2; tap $BALL; wait_ "他說的話聽成：播放羊毛衫" 20 && pass "紀錄寫出聽成什麼" || fail "紀錄沒寫"; grep PROMPT -A60 $OUT/gemini.txt | grep -q "常講的人名：楊乃一" && pass "人名有告訴 Gemini" || fail "人名沒帶到"; app --es cmd stop --ez bg true; sleep 5; app; sleep 3; row "常講的人名"; sleep 1; shot 06b-人名 0; back; back; home; sleep 3
fresh; app --es slow 0 --ez bg true; app; sleep 3; row "叫名字就會聽"; home; sleep 1; mark; hear xb; wait_ "聽到「" 10 && fail "關掉還會跑出來" || pass "關掉後絕不會自己跑出來"; app; sleep 3; row "叫名字就會聽"; home; sleep 3
say "== F 真的麥克風（每一種都真的打開一次）"
fresh; app --ez realmic true; sleep 3; row "測試麥克風"; wait_ "請拍|可以跟小寶說話了|連不到 Gemini" 70 && pass "真的麥克風跑得完" || fail "真的麥克風卡住"; log | grep "收音方式 [0-9]" | tail -7 >> $R; tapText 回設定; app --ez realmic false --ez bg true
say "== H 出聲時麥克風會停的車機（第二句就不見）"
fresh; br ""; app --ez duplex true --ez bg true; home; sleep 5
for r in 1 2 3; do mark; if [ $r = 1 ]; then dlg '{"heard":"今天星期幾","say":"星期二"}'; tap $BALL; else app --es wav /data/local/tmp/talk.wav --ez bg true; home; sleep 3; dlg '{"heard":"那明天呢","say":"明天是星期三"}'; fi; wait_ "說完了，接著聽" 25 && pass "第 $r 句有回答，還在聽" || { fail "第 $r 句就不見了"; log | tail -12 | cut -c1-200 >> $R; }; done
grep "SCRIPT" $OUT/gemini.txt | tail -2 | awk '{print "  送出有聲音的格數：" $NF}' >> $R; [ "$(grep SCRIPT $OUT/gemini.txt | tail -1 | awk '{print $NF}')" -ge 10 ] && pass "後面的話真的有送出去" || fail "後面的話沒送出去"
log | sed -n "/出聲時麥克風會停/,\$p" | grep -q "收音方式換成" && fail "又亂換收音方式" || pass "收音方式沒有亂換"; wait_ "沒人說話，收起來" 40; sleep 1; shot 08-為什麼收起來 0; app --ez duplex false --ez bg true; home; sleep 5
mark; dlg '{"heard":"現在幾點了","calls":[["end_conversation",{}]],"say":"好"}'; tap $BALL; wait_ "他沒有說再見，繼續聽" 20 && pass "沒說再見就不會走" || fail "沒說再見就走了"; mark; dlg '{"heard":"今天星期幾","calls":[["ignore_noise",{}]],"say":"星期二"}'; wait_ "不是雜音，他說" 20 && pass "他說的話不會被當雜音" || fail "他的話被當雜音"
mark; dlg '{"heard":"好了再見","calls":[["end_conversation",{}]],"say":"掰掰"}'; wait_ "做好了" 20 && pass "說再見就走" || fail "說再見沒走"; sleep 6
mark; touch hold; tap $BALL; wait_ "開始聽" 10; sleep 2; adb shell kill -9 $(adb shell pidof $X); home; wait_ "整個程式被車機關掉" 25 && pass "整個被關掉會留紀錄" || fail "沒留紀錄"; sleep 5
adb logcat -d -b crash | grep -A12 archiekuo | head -20 >> $R; mark; tap $BALL; wait_ "開始聽" 10; adb shell am crash $X; sleep 2; tapText 關閉應用程式; home; wait_ "上次當機" 25 && pass "當機會留原因" || { fail "當機沒留原因"; log | tail -5 >> $R; }; rm -f hold; sleep 5; app; sleep 3; row "最近發生什麼事"; sleep 1; shot 09-紀錄 0; tapText 回設定; home; adb logcat -b crash -c; sleep 3
say "== G 認名字開不起來"
adb shell am force-stop $X; adb shell "sed -i 's#</map>#<int name=\"loading\" value=\"2\" /></map>#' /data/data/$X/shared_prefs/x.xml"; own; home; sleep 6; do_; tap $BALL; wait_ "true 換成指南針" 20 && pass "按圓球照樣能用" || fail "按圓球不能用"
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"; log | grep -q "卡住了，重新開始" && fail "有卡住過" || pass "從頭到尾沒卡住"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

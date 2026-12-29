#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，v3.4 測試 — 作者：ArchieKUO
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
dlg() { sleep 6; echo "$1" > script.json; }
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


YT=app.revanced.android.youtube; yt() { adb shell am start -n $YT/stub.app.Main "$@" >/dev/null; }
T_() { date +%s; }
say "== A 說「我在」"
mark; touch hold; hear xb; wait_ "聽到「小寶小寶」" 12; wait_ "說「我在」" 5 && pass "叫名字後說我在" || fail "沒說我在"; sleep 6; log | tail -n +$MARK | grep -q "說完了，接著聽" && pass "說完就接著聽" || fail "沒有接著聽"; rm -f hold; idle
mark; touch hold; hear xbgo; wait_ "聽到「小寶小寶」" 12; sleep 4; log | tail -n +$MARK | grep -q "說「我在」" && fail "一口氣說時插話了" || pass "一口氣說時不插話"; sleep 8; F=$(gem "FRAMES 100"); say "  $F"; [ "$(echo "$F" | awk '{print $4}')" -gt 8 ] && pass "接著說的話有送出去" || fail "話掉了"; rm -f hold; idle
mark; touch hold; tap $BALL; wait_ "開始聽" 8; sleep 2; log | tail -n +$MARK | grep -q "說「我在」" && fail "按圓球也說我在" || pass "按圓球不說，只有嗶一聲"; rm -f hold; idle

say "== B 等多久才離開"
stay() { mark; dlg '{"heard":"現在幾度","say":"十四度。"}'; tap $BALL; wait_ "說完了，接著聽" 25; A=$(T_); wait_ "沒人說話，收起來" 45; echo $(( $(T_) - A )); }
N=$(stay); say "  預設等了 $N 秒"; [ $N -ge 12 ] && [ $N -le 19 ] && pass "預設大約 15 秒" || fail "預設等了 $N 秒"; sleep 2
app; sleep 3; adb shell input swipe 600 600 600 300 500; sleep 1; shot 01-設定頁 0; mark; X1=$(findText "聊天時等多久才離開"); say "  $X1"
home; sleep 4; adb shell am force-stop $X; adb shell "sed -i 's#</map>#<int name=\"stay\" value=\"30\" /></map>#' /data/data/$X/shared_prefs/x.xml"; home; sleep 8; N=$(stay); [ $N -ge 26 ] && [ $N -le 35 ] && pass "選長，等了 $N 秒" || fail "選長，等了 $N 秒"; sleep 2
mark; sleep 1; tap 100 640; wait_ "開始聽" 8 && pass "剛收起來時按那一條就能繼續聊" || fail "按那一條沒反應"; app --es cmd stop --ez bg true; home; sleep 6; mark; dlg '{"heard":"換指南針","calls":[["car_clock",{"mode":"compass"}]]}'; tap $BALL; wait_ "→ true" 20; A=$(T_); wait_ "音樂可以回來了" 50; N=$(( $(T_) - A )); [ $N -ge 6 ] && [ $N -le 16 ] && pass "選長，換時鐘後還是早點走（$N 秒）" || fail "換時鐘後 $N 秒"
mark; dlg '{"heard":"放歌","calls":[["car_play_song",{"title":"月亮代表我的心","artist":""}]]}'; tap $BALL; wait_ "→ true 正在放" 20; A=$(T_); wait_ "音樂可以回來了" 20; N=$(( $(T_) - A )); [ $N -le 5 ] && pass "放歌後馬上離開（$N 秒）" || fail "放歌後 $N 秒才走"; plays "歌在播" $H 3

say "== C 不理人的 YouTube"
T=60 t "放 YouTube" car_youtube '{"query":"周杰倫 稻香"}' "正在播《"; sleep 2; plays "YouTube 在播" $YT 3
mark; touch hold; tap $BALL; wait_ "開始聽" 8; sleep 2; [ "$(playing $YT)" = 2 ] && pass "會讓的 YouTube：自己停" || fail "沒停"; log | tail -n +$MARK | grep -q "直接按了暫停" && fail "多按了一次" || pass "會讓的不用多按"; rm -f hold; app --es cmd stop --ez bg true; sleep 5; plays "聊完接著播" $YT 3
yt --es deaf 1; sleep 2; mark; touch hold; hear xb; wait_ "聽到「小寶小寶」" 12; wait_ "直接按了暫停" 5 && pass "不讓的 YouTube：按了暫停" || { fail "沒按暫停"; log | tail -5 >> $R; }; [ "$(playing $YT)" = 2 ] && pass "YouTube 真的停了" || fail "YouTube 還在響"; sleep 3; rm -f hold; app --es cmd stop --ez bg true; sleep 5; plays "聊完接著播" $YT 3
mark; dlg '{"heard":"暫停","calls":[["car_music",{"action":"pause"}]]}'; tap $BALL; wait_ "音樂可以回來了" 40; sleep 5; [ "$(playing $YT)" = 2 ] && pass "說暫停後就不會又播" || fail "說暫停後又播"
t "放車機的歌" car_play_song '{"title":"小城故事","artist":""}' "正在放"; sleep 3; mark; dlg '{"heard":"現在幾度","say":"十四度。","sec":1}'; tap $BALL; wait_ "說完了，接著聽" 25; app --es cmd stop --ez bg true; sleep 4; plays "內部音樂照樣接回來" $H 3; [ "$(playing $YT)" != 3 ] && pass "YouTube 不會跑出來" || fail "YouTube 跑出來"
t "停" car_music '{"action":"pause"}' "好了"; sleep 3; mark; dlg '{"heard":"現在幾度","say":"十四度。","sec":1}'; tap $BALL; wait_ "說完了，接著聽" 25; app --es cmd stop --ez bg true; sleep 4; [ "$(playing $H)" != 3 ] && [ "$(playing $YT)" != 3 ] && pass "本來沒放音樂，聊完也不會自己放" || fail "自己放起音樂"

say "== D 自動略過廣告"
yt --es ad "略過"; mark; sleep 9; adb logcat -d -s STUB:I | grep -q "廣告被略過了" && fail "還沒開就按了" || pass "沒打開時不會按"
home; sleep 2; app; sleep 3; for i in 1 2; do adb shell input swipe 600 600 600 330 500; sleep 1; done; shot 02-略過廣告那一行 0; P=$(findText "自動略過 YouTube 廣告"); say "  $P"
adb shell am force-stop $X; adb shell "sed -i 's#</map>#<boolean name=\"skipAds\" value=\"true\" /></map>#' /data/data/$X/shared_prefs/x.xml"; adb shell settings put secure enabled_accessibility_services $X/app.xiaobao.SkipAd; adb shell settings put secure accessibility_enabled 1; sleep 3; home; sleep 5; app; sleep 2; log | grep "自動略過廣告" | tail -1 >> $R
for w in 略過 "Skip" "跳過廣告"; do adb logcat -c; yt --es ad "$w"; sleep 9; adb logcat -d -s STUB:I | grep -q "廣告被略過了" && pass "出現「$w」就自動按" || fail "「$w」沒按"; adb logcat -d -s STUB:I | grep -q "按錯了" && fail "按到別的字" ; done
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

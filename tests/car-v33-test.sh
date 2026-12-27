#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，v3.3＋桌面 v2.6 聲音測試 — 作者：ArchieKUO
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
adb shell pm uninstall --user 0 com.google.android.youtube; adb logcat -G 8M
adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
mk a.mp3 300 月亮代表我的心 鄧麗君; adb push a.mp3 /sdcard/Music/a.mp3; mk b.mp3 330 小城故事 鄧麗君; adb push b.mp3 /sdcard/Music/b.mp3; for f in a b; do adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Music/$f.mp3" >/dev/null; done
for f in xb bb xbgo xbcar talk; do adb push tests/$f.wav /data/local/tmp/$f.wav >/dev/null; done; adb shell chmod 666 /data/local/tmp/*.wav
listen; PYTHONUNBUFFERED=1 python3 xiaobao-car/ci/mock.py > $OUT/gemini.txt 2>&1 & MOCK=$!
adb logcat -c; home; sleep 10; app --es ws ws://10.0.2.2:8765 --es key TESTKEY12345678901234567890 --ez bg true; home; sleep 20


snd() { adb logcat -d -v time -s CarHomeSound:I STUB:I xiaobao:I | tail -n +$((SM+1)); }
sm() { SM=$(adb logcat -d -v time -s CarHomeSound:I STUB:I xiaobao:I | wc -l); }
sw() { for i in $(seq ${2:-10}); do snd | grep -qE "$1" && return 0; sleep 1; done; return 1; }
vol() { adb shell dumpsys audio | sed -n '/STREAM_MUSIC/,/STREAM_ALARM/p' | grep -oE "(streamVolume:|\(default\): )[0-9]+" | grep -oE "[0-9]+$" | tail -1; }
FM=$(ls apks | grep stub-fm | head -1); say "FM 替身：$FM"
LEAVE="TW write 40465,192,129"; say "  音量讀得到：$(vol)"

say "== A FM 不會再把聲音拿走不還"
sm; t "開 FM" car_source '{"name":"fm"}' "FM 打開了"; sw "打開 FM" 5 && pass "記下 FM 開了" || fail "沒記到"
sm; t "說放內部音樂" car_source '{"name":"local"}' "好了"; sw "$LEAVE" 8 && pass "有請原廠 FM 離開" || { fail "沒請 FM 離開"; snd | tail -8 >> $R; }; plays "內部音樂在播" $H 3
t "再開 FM" car_source '{"name":"fm"}' "FM 打開了"; sm; t "說歌名" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; sw "$LEAVE" 8 && pass "說歌名也會請 FM 離開" || fail "說歌名沒請 FM 離開"; plays "歌在播" $H 3
t "又開 FM" car_source '{"name":"fm"}' "FM 打開了"; home; sleep 2; sm; adb shell input tap 620 122; sw "$LEAVE" 8 && pass "用手按「內部音樂」也會" || { fail "用手按沒有"; snd | tail -5 >> $R; }; shot 01-用手切回 1
t "再一次 FM" car_source '{"name":"fm"}' "FM 打開了"; sm; T=60 t "放 YouTube" car_youtube '{"query":"周杰倫 稻香"}' "正在播《"; sw "$LEAVE" 5 && pass "放 YouTube 也會請 FM 離開" || fail "YouTube 沒請 FM 離開"; home; sleep 2
sm; t "平常放歌" car_play_song '{"title":"小城故事","artist":""}' "正在放"; sleep 4; snd | grep -q "$LEAVE" && fail "沒開 FM 也送指令" || pass "沒開 FM 時不會亂送"

say "== B 沒網路時不會自己跳 FM"
T=40 t "聽網路收音機" car_radio '{"station":"ICRT"}' "ICRT"; sm; home; adb shell svc wifi disable; adb shell svc data disable; sleep 75; snd | grep -q "打開 FM" && fail "又自己跳去 FM" || pass "斷網 75 秒，沒有跳去 FM"; adb shell svc wifi enable; adb shell svc data enable; sleep 15

say "== C 沒有聲音時按這裡"
t "先放歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; adb shell media volume --stream 3 --set 0 >/dev/null; say "  音量 $(vol)"; sm; t "說「沒有聲音」" car_sound_fix '{}' "沒有聲音的畫面打開了"; sw "救聲音　測試音" 15 && pass "跑完整套處理" || fail "沒跑完"; snd | grep "救聲音" | sed 's/.*救聲音/  /' >> $R; sleep 2; snd | grep -q "$LEAVE" && pass "請 FM 離開" || fail "沒請 FM 離開"; [ "$(vol)" != 0 ] && pass "音量從 0 調回來（$(vol)）" || fail "音量還是 0"; snd | grep -q "麥克風先讓出來" && pass "小寶先放開麥克風" || fail "小寶沒放開麥克風"; shot 02-沒有聲音 1
tapText 放內部音樂; sleep 3; plays "按「放內部音樂」就播" $H 3; sleep 32; adb shell am broadcast -a x >/dev/null; log | tail -5 | grep -q "等名字" && pass "之後又會等名字" || { sleep 6; log | tail -8 | grep -q "開始等名字" && pass "之後又會等名字" || fail "沒有再等名字"; }
adb shell input tap 890 612; sleep 2; shot 03-設定最上面 1; tapText 自動處理; sleep 6; [ -n "$(findText "再處理一次")" ] && pass "設定裡也能按" || fail "設定裡按不到"; sleep 3; home; sleep 2

say "== D 靜音"
t "放歌" car_play_song '{"title":"小城故事","artist":""}' "正在放"; V=$(vol); t "靜音" car_volume '{"action":"mute"}' "停下來了"; plays "停了" $H 2; [ "$(vol)" = "$V" ] && pass "音量沒有歸零（$V）" || fail "音量變成 $(vol)"; sleep 3; t "取消靜音" car_volume '{"action":"unmute"}' "接著播了"; plays "接著播" $H 3; t "調到 0" car_volume '{"action":"set","value":0}' "音量"; [ "$(vol)" != 0 ] && pass "不會調到完全沒聲音（$(vol)）" || fail "變成 0 了"

say "== E 從舊版更新"
adb shell am force-stop $H; adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; adb logcat -d -v time -s CarHomeSound:I STUB:I >> $OUT/log.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

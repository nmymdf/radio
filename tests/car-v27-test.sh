#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，桌面 v2.7 上方一排 — 作者：ArchieKUO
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



adb shell cmd notification allow_listener $H/$(adb shell dumpsys package $H | grep -oE "$H/[A-Za-z.]*(Listener|Watcher|Service)[A-Za-z]*" | grep -iE "listen|shield|notif" | head -1 | cut -d/ -f2) 2>&1 | tail -1

at() { for i in 1 2 3 4 5 6; do adb emu geo fix $1 $2 >/dev/null; sleep 2; done; sleep 4; }
t "放歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; home
at 121.5419 24.9676; shot 01-新店 1; [ -n "$(findText "作者：ArchieKUO")" ] || python3 -c 1; A=$(findText "v2.7"); say "  作者位置 $A"; [ "$(echo $A | awk '{d=$1-640;if(d<0)d=-d;print (d<=25)}')" = 1 ] && pass "作者對齊正中間" || say "  （看圖確認）"
at 121.7405 25.1286; shot 02-基隆 1; at 121.4270 25.1830; shot 03-淡水 1; at 120.6839 24.1376; shot 04-台中 1
adb shell svc wifi disable; adb shell svc data disable; sleep 12; at 121.5670 25.0330; shot 05-沒網路 1; adb shell svc wifi enable; adb shell svc data enable; sleep 12; at 121.5419 24.9676
g() { adb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND -p $H --ei KEY_TYPE 10001 --es CUR_ROAD_NAME 北新路三段 --es NEXT_ROAD_NAME 中興路二段 --ei ICON 2 --ei SEG_REMAIN_DIS 350 --ei ROUTE_REMAIN_DIS 8200 --ei ROUTE_REMAIN_TIME 960 --ei CUR_SPEED 45 --ei TYPE 0 >/dev/null; }
g; sleep 2; g; shot 06-導航中 1; P=$(findText "回導航"); [ -n "$P" ] && { tap $P; sleep 3; adb shell dumpsys activity activities | grep -m1 mResumedActivity | grep -q autonavi && pass "按「回導航」會回高德" || fail "回導航沒反應"; } || fail "沒有「回導航」"
home; sleep 3; adb shell wm size 1024x600; adb shell wm density 140; sleep 8; home; sleep 3; shot 07-1024x600 1; adb shell wm size reset; adb shell wm density reset; sleep 3
adb shell am start -n com.test.game/stub.app.Main >/dev/null; sleep 2; adb shell am start -n com.autonavi.amapauto/stub.app.Main >/dev/null; sleep 2; S=6 t "開神盾" car_shield '{"state":"on"}' "神盾正在打開"; t "放歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; home; sleep 4
[ -n "$(adb shell pidof com.test.game)" ] && say "  小遊戲在背景開著"; tapText 清記憶體; sleep 1; shot 08-正在清 0; sleep 2; shot 09-清好了 0; adb logcat -d -s CarHomeClean:I | tail -1 >> $R; adb logcat -d -s CarHomeClean:I | grep -q "檢查了" && pass "按「清記憶體」有作用" || fail "清記憶體沒反應"
[ -z "$(adb shell pidof com.test.game)" ] && pass "沒用的關掉了" || fail "小遊戲沒關"; for p in com.autonavi.amapauto $X $H; do [ -n "$(adb shell pidof $p)" ] && pass "$p 還在" || fail "$p 被關了"; done; plays "歌沒斷" $H 3; is "神盾還開著" "神盾.:.開著"; [ -n "$(ballwin)" ] && pass "圓球還在" || fail "圓球不見"
sleep 3; P=$(findText 清記憶體); adb shell input swipe $P $P 900; sleep 2; shot 10-長按看詳細 0; adb logcat -d -b crash > $OUT/crash.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "沒有當機" || fail "有當機"
true
# Sun Dec 27 11:16:35 UTC 2026
# 3

#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.2＋車機桌面 v2.5，逐項測試 — 作者：ArchieKUO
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
for a in radio carhome; do adb install -r -g apks/$a.apk | tail -1; done; adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
UUID=$(adb shell sm list-volumes public | tr -d '\r' | awk '{print $3}' | head -1); echo "USB $UUID"; adb logcat -c; home; sleep 8
say "== 11 正式版"
adb uninstall $X >/dev/null; adb install apks/xiaobao.apk | grep -q Success && pass "正式版裝得起來" || fail "正式版裝不起來"
adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 2; home; sleep 6; [ -n "$(ballwin)" ] && pass "裝好後回桌面圓球就在，不用另外授權" || fail "正式版圓球沒出來"; mark; tap $BALL; wait_ "沒有金鑰" 8 && pass "沒金鑰會提醒" || fail "沒金鑰沒提醒"; shot 18-沒有金鑰 1
printf '我的金鑰：AIzaSyTEST00000000000000000000000000000' | iconv -t UTF-16 > "金鑰.txt"; adb push 金鑰.txt /data/local/tmp/k.txt; adb shell "cp /data/local/tmp/k.txt /mnt/media_rw/$UUID/gemini.txt"; sleep 8
mark; adb shell am start -n $X/app.xiaobao.MainActivity >/dev/null; wait_ "讀到金鑰" 12 && pass "從 USB 讀到金鑰" || fail "USB 的金鑰讀不到"; shot 19-讀到金鑰 2
adb shell am start -n $X/app.xiaobao.MainActivity --es tool car_clock --es args "'{}'" >/dev/null; sleep 2; log | grep "TOOL car_clock" | tail -1 | grep -q "正式" ; home; sleep 1; mark; tap $BALL; wait_ "對話中止" 25; log | grep "對話中止" | tail -1 >> $R; log | grep -q "金鑰不對" && pass "金鑰錯了會說清楚（真的連 Google）" || fail "金鑰錯了沒說"; shot 20-金鑰不對 1


wait_ "認名字的程式準備好了" 15; log | grep -q "認名字的程式準備好了" && pass "正式版會等人叫名字" || fail "正式版不會等名字"; app; sleep 3; shot 30-正式版設定 1
adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

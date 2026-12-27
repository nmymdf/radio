#!/bin/bash
# 雲端模擬車機（Android 9）：小寶車機版 v3.0＋車機桌面 v2.2，v3.1 新功能測試 — 作者：ArchieKUO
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

curl -sSfL -o apks/v23.apk https://github.com/nmymdf/radio/releases/download/carhome-latest/carhome-v2.3.apk || say "  （v2.3 已不在下載區）"
ver() { adb shell dumpsys package $H | grep -E "versionCode|versionName" | tr -d '\r' | tr '\n' ' '; }
ins() { adb install -r -g "$1" 2>&1 | tail -1; }
say "== 1 重現：還原檔裝好後再裝 v2.3"
adb uninstall $H >/dev/null 2>&1
say "  還原檔：$(ins apks/carhome-restore.apk) $(ver)"; [ -s apks/v23.apk ] && say "  再裝 v2.3：$(ins apks/v23.apk)"
say "== 2 您的情形：還原檔＋小寶，直接蓋 v2.4"
say "  小寶：$(ins apks/xiaobao.apk)"; home; adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow; home; sleep 12
ID1=$(adb shell cat /data/data/$H/shared_prefs/sync.xml | md5sum); O=$(ins apks/carhome.apk); say "  v2.4：$O $(ver)"; echo "$O" | grep -q Success && pass "蓋得過還原檔" || fail "蓋不過還原檔"
ver | grep -q "2.4" && pass "版本是 2.4" || fail "版本不對"; home; sleep 8; [ "$ID1" = "$(adb shell cat /data/data/$H/shared_prefs/sync.xml | md5sum)" ] && pass "飛鴿傳書配對資料還在" || fail "配對資料變了"; shot 01-桌面 1
adb shell am start -n $X/app.xiaobao.MainActivity >/dev/null; sleep 5; [ -n "$(findText "已連上（v2.4）")" ] && pass "小寶說車機桌面已連上" || fail "小寶連不到"; shot 02-小寶設定頁 1
say "== 3 原來的 v2.1 直接蓋 v2.4"
adb uninstall $H >/dev/null; say "  v2.1：$(ins apks/carhome-v2.1.apk) $(ver)"; O=$(ins apks/carhome.apk); echo "$O" | grep -q Success && pass "蓋得過原來的 v2.1" || fail "蓋不過：$O"
say "== 4 全新安裝"; adb uninstall $H >/dev/null; O=$(ins apks/carhome.apk); echo "$O" | grep -q Success && pass "全新安裝" || fail "$O"
say "== 5 用車機上的安裝程式（點檔案安裝）"; adb uninstall $H >/dev/null; ins apks/carhome-restore.apk; adb push apks/carhome.apk /data/local/tmp/c.apk >/dev/null; adb shell pm install -r /data/local/tmp/c.apk | tee -a $R | grep -q Success && pass "從機內檔案安裝" || fail "機內安裝"
home; sleep 6; shot 03-最後 1; adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c archiekuo $OUT/crash.txt); [ "$N" = 0 ] && pass "沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

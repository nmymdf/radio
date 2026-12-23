#!/bin/bash
# 雲端模擬車機測試（Android 9、橫向 1280x720）— 作者：ArchieKUO
# 測試 車機桌面 v2.0：配對與自動找到手機
set -x
OUT=results
mkdir -p $OUT
shot() { sleep ${2:-3}; adb exec-out screencap -p > $OUT/$1.png; echo "shot $1"; }
tap() { adb shell input tap $1 $2; }
hold() { adb shell input swipe $1 $2 $1 $2 ${3:-1300}; }
home() { adb shell input keyevent 3; }
back() { adb shell input keyevent 4; }

# 找畫面上的文字並點它（$1＝文字，$2＝prefix 表示開頭符合即可）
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
# 分隔線位置（x）
divX() { adb shell dumpsys window windows | grep -A25 "Window{[0-9a-f]* u0 DockedStackDivider}:" | grep -o "mFrame=\[[-0-9]*,[-0-9]*\]\[[-0-9]*," | head -1 | sed 's/mFrame=\[\([-0-9]*\),[-0-9]*\]\[\([-0-9]*\),/\1 \2/' | awk '{x=int(($1+$2)/2); if (x<3) x=3; print x}'; }
dragDiv() { local x; x=$(divX); [ -n "$x" ] && adb shell input swipe $x 360 $1 360 1500; echo "divider $x -> $1"; }
# 金色浮動按鈕中心
floatXY() { adb shell dumpsys window windows | grep -A25 "Window{[0-9a-f]* u0 com.archiekuo.carhome}:" | grep -o "mFrame=\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]" | head -1 | sed 's/mFrame=\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]/\1 \2 \3 \4/' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'; }
# 在設定裡往下捲直到看到文字再點
scrollTap() {
  for i in 1 2 3 4 5 6; do
    local xy; xy=$(findText "$1" "$2")
    if [ -n "$xy" ]; then tap $xy; echo "scrollTap OK: $1"; return; fi
    adb shell input swipe 640 600 640 260 500; sleep 1
  done
  echo "scrollTap MISSING: $1"
}

SDK=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
[ "$SDK" -lt 26 ] && home() { adb shell am start -n com.archiekuo.carhome/.MainActivity >/dev/null; }
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb install -r -g apks/carhome.apk
for p in READ_MEDIA_AUDIO POST_NOTIFICATIONS ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION RECORD_AUDIO READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do adb shell pm grant com.archiekuo.carhome android.permission.$p || true; done
adb shell appops set com.archiekuo.carhome SYSTEM_ALERT_WINDOW allow || true
adb shell appops set com.archiekuo.carhome MANAGE_EXTERNAL_STORAGE allow || true
adb shell getprop ro.build.version.release > $OUT/android.txt
adb shell cmd package set-home-activity com.archiekuo.carhome/.MainActivity || true
adb root; sleep 4; adb wait-for-device
mk() { ffmpeg -y -loglevel error -f lavfi -i "sine=frequency=$2:duration=$3" -c:a libmp3lame -b:a 96k "$1"; }
# ---- 真實流程：車機連 Wi-Fi、開桌面、開飛鴿傳書、掃碼 ----
adb shell svc wifi enable; sleep 6
adb emu redir add udp:46454:45454; adb emu redir add tcp:46455:45455; adb emu redir list
adb shell ip addr | grep "inet " > $OUT/net.txt; adb shell ip route >> $OUT/net.txt; adb shell dumpsys connectivity | grep "NetworkAgentInfo" >> $OUT/net.txt
adb logcat -c; home; sleep 12
mkdir -p peer; mk peer/配對後的歌.mp3 440 45
code() { adb shell cat /data/data/com.archiekuo.carhome/shared_prefs/sync.xml > /tmp/s.xml; python3 - <<'PY'
import re
x = open('/tmp/s.xml', encoding='utf-8').read()
g = lambda n: re.search(r'<string name="%s">([^<]*)' % n, x).group(1)
print(f'ARCHIESYNC2|{g("key")}|{g("id")}|0|10.0.2.15|車機')
PY
}
run() { # $1=模式 $2=檔名
  adb shell am force-stop com.archiekuo.carhome; adb shell "run-as com.archiekuo.carhome true; rm -f /data/data/com.archiekuo.carhome/files/peers.json"
  home; sleep 10; tapText "飛鴿傳書"; sleep 2; tapText "配對新裝置"; shot $2-1-掃碼畫面 2; back; sleep 1
  tapText "飛鴿傳書"; shot $2-2-配對前 2
  C=$(code); echo "== $1 $C" >> $OUT/phone-log.txt
  python3 tests/pigeon_phone.py peer $OUT/phone-log.txt "$C" $1 >/dev/null 2>&1 & P=$!
  sleep 14; shot $2-3-配對後 0
  tapText "立即同步"; sleep 14; shot $2-4-按立即同步後 0
  adb shell "find /sdcard/同步區 -type f" >> $OUT/phone-log.txt
  kill $P; sleep 30; shot $2-5-手機關掉App後 0
}
run join A-手機已配對過電腦
adb shell "rm -f /sdcard/同步區/*.mp3"; mv peer/配對後的歌.mp3 peer/第二首.mp3
run adopt B-手機第一次配對
adb logcat -d | grep -i "PhoneSync\|CarHome\|beacon\|serve\|AndroidRuntime" | tail -120 > $OUT/app-log.txt
adb logcat -d -b crash > $OUT/crash-log.txt
true

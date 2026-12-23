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
# ---- 車機連「熱點」：熱點主機（閘道）＝假手機；廣播收不到 ----
adb shell svc wifi enable; sleep 8
GW=$(adb shell dumpsys wifi | grep -o "gateway [0-9.]*" | head -1 | awk '{print $2}'); GW2=$(adb shell ip route show table all | grep "default via [0-9.]* dev wlan0" | head -1 | awk '{print $3}'); echo "gw=$GW / $GW2"
for g in $GW $GW2; do adb shell iptables -t nat -I OUTPUT -d $g -p tcp --dport 45455 -j DNAT --to-destination 10.0.2.2:45455; done
adb forward tcp:46455 tcp:45455
adb shell ip route show table all | grep default > $OUT/net.txt; adb shell iptables -t nat -L OUTPUT -n >> $OUT/net.txt
adb logcat -c
mkdir -p peer; mk peer/第一首.mp3 440 45; head -c 24000000 /dev/urandom > peer/大檔案.mp4
code() { adb shell cat /data/data/com.archiekuo.carhome/shared_prefs/sync.xml > /tmp/s.xml; python3 - <<'PY'
import re
x = open('/tmp/s.xml', encoding='utf-8').read()
g = lambda n: re.search(r'<string name="%s">([^<]*)' % n, x).group(1)
print(f'ARCHIESYNC2|{g("key")}|{g("id")}|0|192.168.232.2|車機')
PY
}
LOG=$OUT/phone-log.txt
phone() { python3 tests/pigeon_phone.py peer $LOG "$C" $1 >>$OUT/phone-err.txt 2>&1 & P=$!; }
files() { { echo "== $1"; adb shell "find /sdcard/同步區 -type f | while read f; do ls -l \"\$f\"; done"; } >> $OUT/state.txt; }
home; sleep 12; tapText "飛鴿傳書"; sleep 9; shot 01-手機沒開App 0
back; sleep 1; C=$(code)
touch cut.flag; phone join; sleep 9; tapText "飛鴿傳書"; shot 02-掃碼後已連線 3
tapText "立即同步"; shot 03-傳檔中 3
sleep 28; shot 04-傳到一半斷線 0; files "斷線時"
tapText "立即同步"; shot 05-斷線時按立即同步 12
echo "== 車子熄火再發動（關掉重開），手機回來，不按任何按鈕" >> $LOG
adb shell am force-stop com.archiekuo.carhome; home; sleep 8; tapText "飛鴿傳書"; sleep 2
phone resume; sleep 9; shot 06-自動接著傳 0; sleep 25; shot 07-傳完 0; files "接著傳之後"
adb pull /sdcard/同步區 pulled >/dev/null; { echo "== 內容核對"; sha256sum peer/* pulled/大檔案.mp4 pulled/第一首.mp3; } >> $OUT/state.txt
echo "== 手機上按立即同步（通知車機來拿）" >> $LOG
kill $P; sleep 1; mk peer/手機按同步.mp3 520 45; phone resume; sleep 12; touch notify.flag; sleep 14; files "手機按同步後"; shot 08-手機按同步 0
echo "== 手機關掉30秒" >> $LOG
kill $P; sleep 32; shot 09-手機關掉App 0
adb shell svc wifi disable; sleep 14; shot 10-車機沒連熱點 0
adb shell svc wifi enable; sleep 12
for g in $GW $GW2; do adb shell iptables -t nat -C OUTPUT -d $g -p tcp --dport 45455 -j DNAT --to-destination 10.0.2.2:45455 || adb shell iptables -t nat -I OUTPUT -d $g -p tcp --dport 45455 -j DNAT --to-destination 10.0.2.2:45455; done
echo "== 手機第一次配對（車機名單是空的，手機沒有通知車機）" >> $LOG
adb shell am force-stop com.archiekuo.carhome; adb shell rm -f /data/data/com.archiekuo.carhome/files/peers.json; mk peer/第一次配對.mp3 600 45
C=$(code); home; sleep 8; phone adopt; sleep 9; tapText "飛鴿傳書"; shot 11-第一次配對 3; tapText "立即同步"; sleep 9; shot 12-第一次配對-同步後 0; files "第一次配對後"
kill $P
adb logcat -d | grep "PhoneSync\|AndroidRuntime" | tail -80 > $OUT/app-log.txt
adb logcat -d -b crash > $OUT/crash-log.txt
true
# v2.1 定稿

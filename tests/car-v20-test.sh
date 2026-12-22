#!/bin/bash
# 雲端模擬車機測試（Android 9、橫向 1280x720）— 作者：ArchieKUO
# 測試 車機桌面 v2.0：歌曲搬到 USB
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
# ---- 虛擬 USB ----
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 28 ]; then
  # 舊版 Android：讓 App 看得到這支 USB（車機本來就看得到）
  adb shell sm set-force-adoptable true; sleep 12
fi
if ! adb shell sm list-volumes public | grep -q mounted; then
  adb shell sm set-virtual-disk true; sleep 5
  DISK=$(adb shell sm list-disks | tr -d '\r' | head -1); echo "disk=$DISK"
  adb shell sm partition $DISK public; sleep 8
fi
adb shell sm list-volumes all | tee $OUT/volumes.txt
VOL=$(adb shell sm list-volumes public | tr -d '\r' | head -1 | awk '{print $1}')
UUID=$(adb shell sm list-volumes public | tr -d '\r' | head -1 | awk '{print $3}')
echo "vol=$VOL uuid=$UUID" | tee -a $OUT/volumes.txt
mk() { ffmpeg -y -loglevel error -f lavfi -i "sine=frequency=$2:duration=$3" -c:a libmp3lame -b:a 96k "$1"; }
mkdir -p old peer/音樂/鄧麗君
for i in 1 2 3; do mk old/老歌$i.mp3 $((300+i*50)) 40; done
mk old/同名歌.mp3 700 40
adb shell mkdir -p /mnt/media_rw/$UUID/我的音樂
adb push old /data/local/tmp/; adb shell "cp /data/local/tmp/old/*.mp3 /mnt/media_rw/$UUID/我的音樂/; ls /mnt/media_rw/$UUID/我的音樂"
adb shell am force-stop com.archiekuo.carhome
{ adb shell dumpsys mount | grep -A4 'VolumeInfo{public'; adb shell ls -la /storage /storage/$UUID; } >> $OUT/volumes.txt 2>&1
state() { set +x; { echo "== $1"; echo "-- USB"; adb shell "ls -la /mnt/media_rw/$UUID/我的音樂"; echo "-- 車機同步區"; adb shell "find /data/media/0/同步區 -type f"; echo "-- 傳過"; grep -c get $OUT/peer-log.txt; } >> $OUT/state.txt 2>&1; set -x; }
home; sleep 25
tapText "設定"; sleep 3
scrollTap "收到的歌曲放到 USB"
shot 01-選資料夾 8
XY=$(findText "4 首歌"); echo "row $XY"; tap $XY
shot 02-請按允許 4
findText "ALLOW"; grep -o 'text="[^"]*"' /tmp/ui.xml | sort -u > $OUT/dialog.txt
tapText "ALLOW"; tapText "Allow"
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 29 ]; then
  sleep 2; tapText "ALLOW ACCESS TO" prefix; tapText "Allow access to" prefix; tapText "USE THIS FOLDER"; sleep 3
  shot 02b-第二層允許 1; tapText "ALLOW"; tapText "Allow"
fi
shot 03-設定好了 4
state "設定好"
# ---- 假手機傳三首歌（一首和 USB 上同名但內容不同） ----
mk peer/音樂/鄧麗君/新歌一.mp3 440 45; mk peer/音樂/新歌二.mp3 480 45; mk peer/同名歌.mp3 900 45
python3 tests/pigeon_peer.py peer $OUT/peer-log.txt >/dev/null 2>&1 &
sleep 2
pull() { adb shell am start -n com.archiekuo.carhome/.MainActivity --es test_pigeon_ip 10.0.2.2 >/dev/null; }
pull; sleep 9
shot 04-收到歌搬到USB 0
sleep 12; state "收到三首後"
back; back; sleep 1; tapText "飛鴿傳書"
shot 05-飛鴿傳書頁 3
pull; sleep 25; state "再同步一次（不應該重傳）"
back; sleep 1
tapText "內部音樂"; sleep 2; tapText "選歌"
shot 06-內部音樂 6
back
# ---- 拔掉 USB，再傳一首 ----
adb shell sm unmount $VOL; sleep 5
pkill -f pigeon_peer.py; sleep 1
mk peer/拔掉後的歌.mp3 520 45
python3 tests/pigeon_peer.py peer $OUT/peer-log.txt >/dev/null 2>&1 &
sleep 2; pull; sleep 9
shot 07-USB拔掉-先留車機 0
sleep 10
{ echo "== 拔掉時"; adb shell "find /data/media/0/同步區 -type f"; } >> $OUT/state.txt
tapText "飛鴿傳書"; shot 08-等USB 3
adb shell sm mount $VOL; sleep 22
shot 09-插回-已搬 1
sleep 5; state "插回後"
# ---- 重開車機桌面後還記得、還能寫 ----
adb shell am force-stop com.archiekuo.carhome; home; sleep 15
mk peer/重開後的歌.mp3 560 45; pkill -f pigeon_peer.py; sleep 1
python3 tests/pigeon_peer.py peer $OUT/peer-log.txt >/dev/null 2>&1 &
sleep 2; pull; sleep 25; state "重開後"
tapText "設定"; sleep 3; adb shell input swipe 640 600 640 330 500
shot 10-設定頁 2
# 核對內容完全一樣
adb pull /mnt/media_rw/$UUID/我的音樂 usbback >/dev/null
{ echo "== 內容核對"; find peer old usbback -name "*.mp3" -exec sha256sum {} \; | sort | awk '{print substr($1,1,12), $2, $3}'; } >> $OUT/state.txt
adb logcat -d -s CarHomeUSB:* > $OUT/usb-log.txt
adb logcat -d -b crash > $OUT/crash-log.txt || true
pkill -f pigeon_peer.py || true

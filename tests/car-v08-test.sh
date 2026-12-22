#!/bin/bash
# 雲端模擬車機測試（Android 10、橫向 1280x720）— 作者：ArchieKUO
# 測試 車機桌面 v0.8：飛鴿傳書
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

adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb install -r -g apks/radio.apk
adb install -r -g apks/carhome.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION RECORD_AUDIO READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
  adb shell pm grant com.archiekuo.carhome android.permission.$p || true
done
adb shell appops set com.archiekuo.carhome SYSTEM_ALERT_WINDOW allow || true
adb shell appops set com.archiekuo.carhome REQUEST_INSTALL_PACKAGES allow || true
adb shell cmd package set-home-activity com.archiekuo.carhome/.MainActivity || true
adb emu geo fix 121.5419 24.9676
adb shell am force-stop com.archiekuo.carhome
home
shot 01-桌面-飛鴿傳書方塊 25
tapText "飛鴿傳書"
shot 02-飛鴿傳書-還沒配對 4
tapText "配對新裝置"
shot 03-配對QRCode 4
back; sleep 2

# ---- 假手機：準備同步區的檔案 ----
mkdir -p peer/音樂 peer/照片 peer/App
ffmpeg -loglevel error -f lavfi -i "sine=frequency=440:duration=45" -c:a libmp3lame -b:a 96k peer/音樂/測試歌曲.mp3
ffmpeg -loglevel error -f lavfi -i "testsrc=size=1280x720:rate=1:duration=1" -frames:v 1 peer/照片/測試照片.jpg
head -c 30000000 /dev/urandom > peer/大影片.mp4
cp apks/radio.apk peer/App/網路收音機.apk
(python3 tests/pigeon_peer.py peer $OUT/peer-log.txt >/dev/null 2>&1 &)
sleep 2
adb logcat -c
adb shell am start -n com.archiekuo.carhome/.MainActivity --es test_pigeon_ip 10.0.2.2
sleep 4
shot 04-接收中-進度 2
sleep 25
shot 05-收到新版本-安裝提示 2
tapText "等一下再裝"
sleep 2
shot 06-收到的檔案清單 2
back; sleep 2
shot 07-桌面-方塊綠色 2
adb shell ls -la /sdcard/同步區 /sdcard/同步區/音樂 /sdcard/同步區/App > $OUT/sync-dir.txt 2>&1
adb logcat -d -s PhoneSync:* > $OUT/sync-log.txt
# 內部音樂有沒有出現測試歌曲
tapText "內部音樂"; sleep 2
tapText "選歌"
shot 08-內部音樂-選歌 4
back; sleep 1
# 按安裝（系統的安裝確認畫面）
tapText "飛鴿傳書"; sleep 3
tapText "安裝"
shot 09-按安裝-系統確認 5
adb logcat -d -b crash > $OUT/crash-log.txt || true
pkill -f pigeon_peer.py || true

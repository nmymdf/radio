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
say "== 準備"
for a in radio carhome xiaobao-test; do adb install -r -g apks/$a.apk | tail -1; done
for a in apks/stub-*.apk; do adb install -r $a 2>&1 | tail -1; done
adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
mk a.mp3 300 月亮代表我的心 鄧麗君; adb push a.mp3 /sdcard/Music/a.mp3; mk b.mp3 330 小城故事 鄧麗君; adb push b.mp3 /sdcard/Music/b.mp3; for f in a b; do adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Music/$f.mp3" >/dev/null; done; sleep 4
listen; python3 xiaobao-car/ci/mock.py > $OUT/gemini.txt 2>&1 & MOCK=$!
adb logcat -c; home; sleep 10; app --es ws ws://10.0.2.2:8765 --es key TESTKEY12345678901234567890 --ez bg true; home; sleep 5
YT=com.google.android.youtube; sleep 12
T=60 t "真的 YouTube：播楊乃一" car_youtube '{"query":"楊乃一|杨乃一"}' "正在播《"; sleep 15; top_ | tee -a $R | grep -q "youtube" && pass "停在 YouTube，沒有跑去瀏覽器" || fail "跑去瀏覽器了"; shot 00-真的YouTube 1; adb logcat -d | grep -aE "START u0.*(youtube|chrome)" | tail -5 | cut -c1-260 >> $R; say "  真的 YouTube 狀態 $(playing $YT)"
home; adb shell pm uninstall --user 0 com.google.android.youtube; YT=app.revanced.android.youtube; sleep 14

yt() { say "  YouTube 狀態 $(playing $YT)（3＝播放中、2＝暫停）；$(top_ | grep -o 'u0 [^ ]*')"; }
shot 01-時鐘 1

say "== A YouTube 直接播"
t "放車機的歌" car_play_song '{"title":"月亮代表我的心","artist":""}' "正在放"; plays "歌在播" $H 3
T=60 t "播楊乃一" car_youtube '{"query":"楊乃一|杨乃一"}' "正在播《"; log | grep -E "YouTube 找|YouTube 播放：|YouTube 影片" | tail -2 >> $R
sleep 15; yt; shot 02-楊乃一 1; [ "$(playing $H)" != 3 ] && pass "車機的歌先停了" || fail "兩邊一起出聲"
T=60 t "播周杰倫青花瓷" car_youtube '{"query":"周杰倫 青花瓷|周杰伦 青花瓷"}' "正在播《.*青花瓷"; log | grep -E "YouTube 找|YouTube 播放：|YouTube 影片" | tail -2 >> $R; sleep 15; yt; shot 03-青花瓷 1; plays "YouTube 真的在播" $YT 3
t "下一個" car_music '{"action":"next"}' "正在播《"; sleep 12; yt; shot 04-下一個 1; plays "下一部在播" $YT 3
t "第三個" car_youtube_other '{"which":"3"}' "正在播《"; sleep 8
t "上一個" car_youtube_other '{"which":"previous"}' "正在播《"; sleep 8
t "沒有第 99 部會說清楚" car_youtube_other '{"which":"99"}' "清單只有"
t "暫停" car_music '{"action":"pause"}' "好了"; plays "YouTube 停了" $YT 2
t "繼續" car_music '{"action":"play"}' "好了"; plays "YouTube 又播了" $YT 3
adb logcat -d -s ActivityManager:I ActivityTaskManager:I | grep -aE "START.*watch" | cut -c1-200 | tail -3 >> $R

say "== B 用說的（按圓球整段對話）"
home; sleep 3; mark; dlg '{"heard":"打開 YouTube 播放楊乃一","calls":[["car_youtube",{"query":"楊乃一|杨乃一"}]]}'; tap $BALL; wait_ "YouTube 播放：" 60 && pass "說「打開 YouTube 播放楊乃一」" || { fail "用說的播不了"; log | tail -8 | cut -c1-250 >> $R; }
wait_ "音樂可以回來了" 30 && pass "說完自動收起來" || fail "沒有收起來"; sleep 15; yt; shot 05-用說的播 1; plays "YouTube 在播" $YT 3
mark; dlg '{"heard":"暫停","calls":[["car_music",{"action":"pause"}]]}'; tap $BALL; wait_ "音樂可以回來了" 30; sleep 6; yt; [ "$(playing $YT)" = 2 ] && pass "說暫停後，真的停著" || fail "說暫停後又自己播"
mark; dlg '{"heard":"繼續","calls":[["car_music",{"action":"play"}]]}'; tap $BALL; wait_ "音樂可以回來了" 30; sleep 6; yt; plays "說繼續後又播" $YT 3
mark; dlg '{"heard":"放月亮代表我的心","calls":[["car_play_song",{"title":"月亮代表我的心","artist":""}]]}'; tap $BALL; wait_ "音樂可以回來了" 30; plays "改放車機的歌" $H 3; sleep 4; yt; [ "$(playing $YT)" != 3 ] && pass "YouTube 讓開了" || fail "YouTube 還在出聲"
t "下一首是車機的歌" car_music '{"action":"next"}' "好了"; is "換成小城故事" "小城故事"
T=60 t "再放 YouTube" car_youtube '{"query":"周杰倫 稻香"}' "正在播《"; sleep 3; plays "YouTube 在播" $YT 3; home; sleep 3; adb shell input tap 620 396; plays "回桌面，用手按播放" $H 3; adb shell am start -n com.autonavi.amapauto/stub.app.Main >/dev/null; sleep 2
mark; dlg '{"heard":"下一首","calls":[["car_music",{"action":"next"}]]}'; tap $BALL; wait_ "做好了" 30; sleep 3; plays "這時說下一首，是車機的歌" $H 3; [ "$(playing $YT)" != 3 ] && pass "沒有跑去 YouTube" || fail "跑去 YouTube 了"; home; sleep 2

say "== C 清記憶體"
adb shell am start -n com.test.game/stub.app.Main >/dev/null; sleep 2; adb shell am start -n com.autonavi.amapauto/stub.app.Main >/dev/null; sleep 2; home; sleep 2
S=6 t "開神盾" car_shield '{"state":"on"}' "神盾正在打開"; home; sleep 6; adb shell pidof com.test.game >/dev/null && say "  小遊戲在背景開著"
T=30 t "清記憶體" car_clean '{}' "現在用了 [0-9]+%"; log | grep 清記憶體 | tail -1 >> $R
[ -z "$(adb shell pidof com.test.game)" ] && pass "沒用的 App 關掉了" || fail "小遊戲沒關"
for p in $H com.archiekuo.radio com.autonavi.amapauto $X; do [ -n "$(adb shell pidof $p)" ] && pass "$p 還在" || { [ $p = com.archiekuo.radio ] && say "  收音機本來就沒開" || fail "$p 被關了"; }; done
plays "清的時候歌沒斷" $H 3; is "神盾還開著" "神盾.:.開著"
home; sleep 9; mark; dlg '{"heard":"清一下記憶體","calls":[["car_clean",{}]],"say":"清好了，現在用了三成。"}'; tap $BALL; sleep 4; shot 06-清記憶體 0; wait_ "清記憶體：檢查了" 30 && pass "用說的清記憶體" || fail "用說的清不了"; app --es cmd stop --ez bg true; sleep 3

say "== D 真的斷網（像熱點關掉）"
home; sleep 1; mark; touch hold; tap $BALL; wait_ "連線成功" 10; sleep 1; T0=$(date +%s); adb shell svc wifi disable; adb shell svc data disable; wait_ "對話中止" 70 && pass "斷網 $(( $(date +%s) - T0 )) 秒後說：$(log | grep 對話中止 | tail -1 | sed 's/.*對話中止：//')" || fail "斷網沒反應"; shot 07-斷網 1; plays "歌接回來" $H 3; rm -f hold; sleep 9
mark; tap $BALL; sleep 5; shot 08-沒網路按圓球 0; log | tail -n +$((MARK+1)) | tail -3 >> $R; sleep 8; app --es cmd stop --ez bg true; adb shell svc wifi enable; adb shell svc data enable; sleep 20
mark; home; sleep 1; dlg '{"heard":"換成大時鐘","calls":[["car_clock",{"mode":"clock"}]]}'; tap $BALL; wait_ "→ true 換成大時鐘了" 30 && pass "網路回來後馬上能用" || fail "網路回來後不能用"; sleep 3; app --es cmd stop --ez bg true

say "== E 設定頁、關閉、被清掉後叫回來"
app; sleep 3; shot 09-設定頁 1; [ -z "$(findText "小寶，按一下說話")" ] && pass "圓球沒有蓋住按鈕" || fail "圓球還在"
for i in 1 2 3; do adb shell input swipe 600 600 600 200 400; sleep 1; done; shot 10-設定頁最下面 1; tapText 關閉; sleep 3; [ -z "$(ballwin)" ] && pass "關閉小寶，圓球收起來" || fail "關不掉"
adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 2; home; sleep 4; [ -z "$(ballwin)" ] && pass "關掉後不會自己跑出來" || fail "關掉又自己跑出來"
app; sleep 3; home; sleep 3; [ -n "$(ballwin)" ] && pass "再打開小寶就回來" || fail "沒回來"
adb shell am force-stop $X; sleep 2; home; sleep 5; [ -n "$(ballwin)" ] && pass "被車機清掉後，按首頁鍵就回來" || fail "被清掉後沒回來"

say "== F 1024×600"
adb shell wm size 1024x600; adb shell wm density 140; sleep 5; adb shell am force-stop $X; sleep 1; home; sleep 6; shot 11-1024x600待機 1
C=$(ballwin | sed 's/[^0-9]/ /g' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'); say "  圓球在 $C"; mark; dlg '{"heard":"附近的便利商店","calls":[["car_navigate",{"query":"咖啡|咖啡|coffee","near":true}]],"say":"找到三家，一號最近，要去第幾個？"}'
tap $C; wait_ "car_navigate" 40 && pass "1024×600 按得到" || fail "1024×600 按不到"; sleep 8; shot 12-1024x600大卡 1; app --es cmd stop --ez bg true; sleep 1; app; shot 13-1024x600設定頁 3; adb shell wm size reset; adb shell wm density reset

adb logcat -d -b crash > $OUT/crash.txt; log > $OUT/log.txt; N=$(grep -c "archiekuo" $OUT/crash.txt); [ "$N" = 0 ] && pass "全程沒有當機" || fail "有當機"
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

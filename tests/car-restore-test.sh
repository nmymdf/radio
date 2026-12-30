#!/bin/bash
# 還原檔（小車 v3.3、大車 v3.8）直接蓋過 v3.8、v4.0：裝得上、金鑰和設定還在、能聊天 — 作者：ArchieKUO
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
own() { adb shell "f=/data/data/$X/shared_prefs/x.xml; chown \$(stat -c %u:%g /data/data/$X) \$f; chmod 660 \$f; restorecon \$f"; }
ver() { adb shell dumpsys package $X | grep -oE "versionCode=[0-9]+|versionName=.*" | tr -d '\r' | head -2 | tr '\n' ' '; }
mock() { [ -n "$MOCK" ] && kill $MOCK 2>/dev/null; sleep 1; PYTHONUNBUFFERED=1 python3 $1 >> $OUT/gemini.txt 2>&1 & MOCK=$!; sleep 2; }
KEY=TESTKEY12345678901234567890
[ "$APP" = r33 ] && CODE=41 || CODE=42
say "== 準備（還原檔：$APP，Android $(cat $OUT/android.txt)）"
for a in radio carhome; do adb install -r -g apks/$a.apk | tail -1; done; for a in apks/stub-*.apk; do adb install -r $a 2>&1 | tail -1; done
adb shell cmd package set-home-activity $H/.MainActivity; adb shell appops set $H SYSTEM_ALERT_WINDOW allow
for f in xb talk yes; do adb push tests/$f.wav /data/local/tmp/$f.wav >/dev/null; done; adb shell chmod 666 /data/local/tmp/*.wav
keep() { # 記下要留著的設定
  pref | tr -d '\r' | grep -E 'name="(key|voice13|say|place|ballY|sens|greet)"' | sort; }
for OLD in v38 v40; do for K in test x86; do
  say "== $OLD（$K）→ 還原檔"
  adb uninstall $X >/dev/null 2>&1; adb logcat -c
  adb install $([ $K = test ] || echo -g) apks/$OLD-$K.apk | grep -q Success || fail "舊版裝不起來"
  [ $OLD = v38 ] && mock new/r38/mock.py || mock xiaobao-car/ci/mock.new.py
  app; sleep 12; [ $K = test ] && { app --es ws ws://10.0.2.2:8765 --es key $KEY --ez bg true; home; sleep 12; }
  # 他用過一陣子的樣子：自己挑過聲音、音量，還有後來版本才有的設定
  adb shell am force-stop $X; pref > /tmp/p.xml
  python3 - $KEY <<'PY'
import re,sys
s=open('/tmp/p.xml',encoding='utf-8').read()
if '<map' not in s: s="<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>\n"
s=s.replace('<map />','<map>\n</map>')
for n in ('key','voice13','say','place','ballY','sens','micKind','smallKind','micOk','micWords','boost','stay','greet','skipAds','car','names'): s=re.sub(r'\s*<(\w+) name="%s"[^>]*?(/>|>[^<]*</\1>)'%n,'',s)
add='''<string name="key">%s</string><string name="voice13">Sulafat</string><int name="say" value="5" /><string name="place">台北</string><float name="ballY" value="0.45" /><string name="sens">high</string>
<int name="micKind" value="3" /><int name="smallKind" value="1" /><boolean name="micOk" value="true" /><boolean name="micWords" value="true" /><float name="boost" value="2.5" /><int name="stay" value="30" /><boolean name="skipAds" value="true" /><string name="car">auto</string><string name="names">測試</string>
'''%sys.argv[1]
open('/tmp/p.xml','w',encoding='utf-8').write(s.replace('</map>',add+'</map>'))
PY
  adb push /tmp/p.xml /data/data/$X/shared_prefs/x.xml >/dev/null; own; app; sleep 15; home; sleep 3
  B=$(keep); say "  蓋之前：$(ver)"; [ $(echo "$B" | wc -l) -ge 6 ] || { fail "設定沒放好"; pref >> $R; }
  [ "$APP" = r33 ] || [ "$APP" = r38 ] || fail "APP 不對"
  O=$(adb install -r apks/$APP-$K.apk 2>&1 | tail -1); echo "$O" | grep -q Success && pass "直接蓋過去" || fail "蓋不過去：$O"
  say "  蓋之後：$(ver)"; ver | grep -q "versionCode=$CODE" && pass "編號 $CODE" || fail "編號不對"
  mock new/$APP/mock.py; adb logcat -c; home; sleep 3; app; sleep 20
  A=$(keep); [ "$A" = "$B" ] && pass "金鑰和設定一樣" || { fail "設定變了"; diff <(echo "$B") <(echo "$A") >> $R; }
  shot $APP-$OLD-$K 0; [ -n "$(findText "已經有了")" ] && pass "設定頁寫金鑰已經有了" || fail "設定頁沒看到金鑰"
  home; sleep 5; log | grep -q "開始等名字" && pass "在等名字" || { fail "沒有等名字"; log | tail >> $R; }
  if [ $K = test ]; then
    mark; dlg '{"heard":"今天天氣好嗎","say":"很好，適合出門。","sec":2}'; tap $BALL; wait_ "說完了，接著聽" 25 && pass "按圓球，有回答" || { fail "按圓球沒回答"; log | tail >> $R; }
    for r in 2 3 4; do mark; hear talk; home; sleep 2; dlg "{\"heard\":\"再說一件事 $r\",\"say\":\"第 $r 件事，天空很藍。\",\"sec\":2}"; wait_ "說完了，接著聽" 25 && pass "第 $r 句有回答" || fail "第 $r 句沒回答"; done
    app --es cmd stop --ez bg true; sleep 8; home; mark; dlg '{"heard":"換成指南針","calls":[["car_clock",{"mode":"compass"}]],"say":"好"}'; hear xb; wait_ "聽到「小寶小寶」" 14 && pass "叫得醒" || fail "叫不醒"; wait_ "car_clock" 20 && pass "會做事" || fail "沒做事"; app --es cmd stop --ez bg true; sleep 5
    adb reboot; sleep 25; adb wait-for-device; for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 20; adb root; sleep 3; adb wait-for-device; home; sleep 25; pref | grep -q $KEY && log | grep -q "開始等名字" && pass "重開機後金鑰還在、在等名字" || fail "重開機後不對"
  fi
  log > $OUT/log-$OLD-$K.txt; adb logcat -d -b crash | tee -a $OUT/crash.txt | grep -q "archiekuo.xiaobao" && fail "有當機" || pass "沒有當機"
done; done
say "通過 $(grep -c "  通過" $R) 項，失敗 $(grep -c "××" $R) 項"
true

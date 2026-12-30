#!/bin/bash
# v4.0 第 2 步：用沒改過的 v3.8，在會斷線、卡住、變慢的網路裡重現毛病，只量測、不判定通過失敗 — 作者：ArchieKUO
OUT=results; mkdir -p $OUT; R=$OUT/report.txt; X=com.archiekuo.xiaobao; P=/data/data/$X/shared_prefs/x.xml
say() { echo "$1" | tee -a $R; }
svc() { adb shell am startservice -n $X/app.xiaobao.CarService -a $1 >/dev/null 2>&1; }
app() { adb shell am start -n $X/app.xiaobao.MainActivity "$@" >/dev/null; }
log() { adb logcat -d -v epoch -s xiaobao:I | grep -v "^---"; }
mkjson() { python3 -c 'import json,sys; d=json.loads(sys.argv[2]); d["name"]=sys.argv[1]; print(json.dumps(d,ensure_ascii=False))' "$1" "$2"; }
own() { adb shell "chown \$(stat -c %u:%g /data/data/$X) $P; chmod 660 $P; restorecon $P"; }
# 改設定：停掉、拿掉同名的、加新的
setp() { adb shell am force-stop $X; sleep 1; adb shell "sed -i -E '/name=\"$1\"/d; s#</map>#$2</map>#' $P"; own; }
up_() { app --es ws ws://10.0.2.2:8765 --ez bg true; sleep 5; }
wav() { local n=$1; shift; python3 tests/mkspeech.py /tmp/w.wav "$@"; adb push /tmp/w.wav /data/local/tmp/$n.wav >/dev/null; adb shell chmod 666 /data/local/tmp/$n.wav; }
# 一個情形：名字、劇本、最多等幾秒、說話段落…；SHOT="秒 秒" 拍畫面
run() { local n=$1 c=$2 max=$3; shift 3
  svc stop; sleep 3; mkjson "$n" "$c" > real.tmp; mv real.tmp real.json
  wav w "$@"; app --es wav /data/local/tmp/w.wav --ez bg true; sleep 2; adb shell input keyevent 3; sleep 1
  local L=$(log | wc -l) G=$(wc -l < $OUT/gemini.txt) T0=$(date +%s); svc talk
  while [ $(( $(date +%s) - T0 )) -lt $max ]; do sleep 1
    for s in $SHOT; do [ $(( $(date +%s) - T0 )) -ge $s ] && [ ! -f "$OUT/$n-$s.png" ] && adb exec-out screencap -p > "$OUT/$n-$s.png"; done
    log | tail -n +$((L+1)) | grep -q "音樂可以回來了" && { sleep 2; [ -n "$SHOT" ] && adb exec-out screencap -p > "$OUT/$n-end.png"; break; }; done
  { log | tail -n +$((L+1)) | sed -E 's/^ *([0-9.]+) .*xiaobao *(\([^)]*\))?: /\1 小寶 | /'; tail -n +$((G+1)) $OUT/gemini.txt | sed -E 's/^([0-9.]+) /\1 伺服器 | /'; } | sort -n | awk 'NR==1{t=$1}{x=$1-t;$1="";printf "%6.1f %s\n",x,$0}' > "$OUT/$n.txt"
  say "== $n：$c"; cat "$OUT/$n.txt" >> $R; SHOT=""; }
adb root; sleep 3; adb wait-for-device; adb logcat -G 8M
APP=${APP:-xiaobao}; adb install -r -g apks/$APP-test.apk | tail -1
PYTHONUNBUFFERED=1 python3 xiaobao-car/ci/mock_real.py > $OUT/gemini.txt 2>&1 & MOCK=$!
app --es ws ws://10.0.2.2:8765 --es key TESTKEY12345678901234567890; sleep 8
setp ear '<boolean name="ear" value="false" \/>'; up_
say "Android $(adb shell getprop ro.build.version.release)，$(log | grep -o "小寶車機版.*" | tail -1)，$(log | grep -o "這台車.*" | tail -1)"
FOUR="-2 1.5 -8 1.5 -8 1.5 -8 1.5 -25"; TWO="-2 1.5 -8 1.5 -60"
MANY="-2"; for i in $(seq 14); do MANY="$MANY 1.5 -8.5"; done
A='第一個是桃園國際機場第一航廈三十公里'
net() {
  run "$1-01正常" '{}' 70 $FOUR
  SHOT="16" run "$1-02斷線" '{"events":{"2":"cut"}}' 60 $FOUR
  SHOT="22 30" run "$1-03卡住不恢復" '{"events":{"2":"freeze"}}' 90 $TWO
  run "$1-03b卡住時他一直問" '{"events":{"2":"freeze"}}' 90 -2 1.5 -8 1.5 -6 1.5 -6 1.5 -6 1.5 -60
  run "$1-04卡住8秒" '{"events":{"2":"freeze:8"}}' 60 $TWO
  run "$1-05卡住25秒" '{"events":{"2":"freeze:25"}}' 90 $TWO
  run "$1-06答到一半卡住" '{"events":{"2":"half"}}' 90 $TWO
}
slow() {
  run "$1-07上傳夠快" '{"up":80}' 160 $MANY
  run "$1-08上傳慢一點" '{"up":36}' 200 $MANY
  run "$1-09上傳更慢" '{"up":28}' 200 $MANY
}
more() {
  run "$1-10時間到" '{"events":{"2":"goaway"}}' 60 $FOUR
  run "$1-11停頓0.8秒" '{}' 45 -2 1.5 -0.8 1.5 -10 1.5 -0.8 1.5 -30
  run "$1-12他接話太快" '{}' 45 -2 1.5 -3 3 -30
}
words() {
  run "$1-13說什麼再答一次" "{\"answers\":{\"1\":{\"say\":\"$A\",\"sec\":4},\"2\":{\"heard\":\"什麼\",\"say\":\"$A\",\"sec\":4}}}" 50 -2 1.5 -10 1 -30
  run "$1-14照著小寶的話說" "{\"answers\":{\"1\":{\"say\":\"$A\",\"sec\":4},\"2\":{\"heard\":\"桃園國際機場第一航廈\",\"say\":\"好現在幫你出發\",\"sec\":2}}}" 50 -2 1.5 -10 1.5 -30
  run "$1-15短句" '{"answers":{"2":{"heard":"一號","say":"好現在就帶你去喔","sec":3,"pace":0.3}}}' 50 -2 1.5 -8 1 -30
  run "$1-16連線時斷一次" '{"refuse":1}' 40 -2 1.5 -30
}
extra() {
  run "$1-20這句沒回應" '{"events":{"2":"mute"}}' 60 $TWO
  run "$1-21連續不回應" '{"events":{"2":"mute","3":"mute"}}' 90 -2 1.5 -8 1.5 -25 1.5 -30
  run "$1-22聽到了卻不答" '{"events":{"2":"silent"}}' 60 $TWO
  run "$1-23多答一次" '{"events":{"1":"twice"}}' 45 -2 1.5 -30
  adb shell am force-stop $X; up_; run "$1-24不收自己判斷" '{"nomanual":1}' 50 -2 1.5 -8 1.5 -30; adb shell am force-stop $X; up_
  run "$1-25接不回原來的對話" '{"events":{"2":"cut"},"badhandle":1}' 60 $FOUR
  run "$1-26查資料後斷線" '{"answers":{"1":{"heard":"明天會下雨嗎","calls":[["get_weather",{"place":"台北","latitude":25.04,"longitude":121.56}]]}},"events":{"2":"cut"}}' 60 $FOUR
  run "$1-27斷線接連三次" '{"events":{"1":"cut","2":"cut","3":"cut"}}' 60 $TWO
  run "$1-28只叫名字沒說話" '{}' 40 -30
}
L=今天有三則新聞，第一則是天氣會變冷，記得多穿一件衣服，北部可能會下雨。第二則是高速公路週末車很多，建議早一點出發。第三則是市區開了一間新的圖書館，歡迎大家去看書。
hook() { app "$@" --ez bg true; sleep 1; }
review() {   # 獨立檢查找到的（12/30）：長回答、換語言、旁人說話、換線、回音、車機太慢
  run "$1-30長回答20秒" "{\"answers\":{\"1\":{\"say\":\"$L\",\"sec\":20,\"pace\":0.02}}}" 75 -2 1.5 -24 1.5 -40
  run "$1-31長回答，沒有generationComplete" "{\"nogen\":1,\"answers\":{\"1\":{\"say\":\"$L\",\"sec\":20,\"pace\":0.02}}}" 75 -2 1.5 -24 1.5 -40
  run "$1-32長回答到一半卡12秒" "{\"events\":{\"1\":\"half:12\"},\"answers\":{\"1\":{\"say\":\"$L\",\"sec\":20,\"pace\":0.1}}}" 80 -2 1.5 -40 1.5 -40
  run "$1-33同一句兩邊聽成不同語言" '{"flip":1}' 45 -2 1.5 -60
  run "$1-34旁人說話，它選擇安靜" '{"events":{"1":"silent"},"still":1}' 45 -2 1.5 -60
  run "$1-35換線時沒有接回的號碼" '{"events":{"2":"goaway"},"nohandle":1}' 60 $FOUR
  # 1500 是對照：晚這麼久一定會聽到自己，沒有的話表示假回音沒作用
  for e in 0 150 300 600 1500; do hook --es echo $e; run "$1-36回音$e毫秒" '{"speech":1,"answers":{"1":{"sec":5},"2":{"sec":5}}}' 60 -2 1.5 -11 1.5 -60; done
  hook --es echo 300; run "$1-37有回音，說完馬上接話" '{"speech":1,"answers":{"1":{"sec":5}}}' 60 -2 1.5 -7.2 1 -60; hook --es echo 0
  hook --es slowturn 110; run "$1-38判斷說話太慢" '{}' 60 $FOUR
  hook --es slowturn 0; run "$1-39下一次聊天就恢復" '{}' 40 $TWO
}
case "${PART:-1}" in
6) review 大車;;
7) setp car '<string name="car">small<\/string>'; up_; review 小車;;
1) net 大車; more 大車;;
4) extra 大車;;
2) slow 大車; words 大車
setp plain '<string name="plain">test-live<\/string>'; up_
run "大車-17沒附設定，停頓0.8秒" '{}' 45 -2 1.5 -0.8 1.5 -10 1.5 -0.8 1.5 -30
;;
5) say "######## 連續聊 20 分鐘，中間 Gemini 兩次說時間到了、一次斷線"
L5="-2"; for i in $(seq 24); do L5="$L5 1.5 -10.5"; done; wav five $L5; svc stop; sleep 3
mkjson long '{"events":{"30":"goaway","55":"cut","75":"goaway"}}' > real.json; app --es wav /data/local/tmp/five.wav --ez bg true; sleep 1; svc talk; T0=$(date +%s)
for i in 1 2 3 4; do say "  第 $(( ($(date +%s) - T0) / 60 )) 分鐘：$(adb shell dumpsys meminfo $X | grep -m1 TOTAL)"; sleep 290; adb shell am broadcast -n $X/app.xiaobao.WakeReceiver --es wav /data/local/tmp/five.wav >/dev/null; done
say "  第 $(( ($(date +%s) - T0) / 60 )) 分鐘：$(adb shell dumpsys meminfo $X | grep -m1 TOTAL)"
say "  伺服器聽到 $(grep -c "HEARD" $OUT/gemini.txt) 句，回答完 $(grep -c "ANSWERED" $OUT/gemini.txt) 句；小寶說完 $(log | grep -c "說完：") 次，連線 $(grep -c SETUP $OUT/gemini.txt) 次，中途收起來 $(log | grep -c "音樂可以回來了") 次"
;;
3) setp car '<string name="car">small<\/string>'; up_; say "改成：$(log | grep -o "這台車.*" | tail -1)"
run "小車-02斷線" '{"events":{"2":"cut"}}' 60 $FOUR
run "小車-03卡住不恢復" '{"events":{"2":"freeze"}}' 90 $TWO
run "小車-08上傳慢一點" '{"up":36}' 200 $MANY
run "小車-14照著小寶的話說" "{\"answers\":{\"1\":{\"say\":\"$A\",\"sec\":4},\"2\":{\"heard\":\"桃園國際機場第一航廈\",\"say\":\"好現在幫你出發\",\"sec\":2}}}" 50 -2 1.5 -10 1.5 -30

say "######## 正式版（沒有測試開關的 v3.8）：連線時斷一次，會不會永遠記住「不附設定」"
kill $MOCK; H=generativelanguage.googleapis.com
openssl req -x509 -newkey rsa:2048 -nodes -days 30 -subj "/CN=Fake Test CA" -keyout ca.key -out ca.pem 2>/dev/null
openssl req -newkey rsa:2048 -nodes -subj "/CN=$H" -keyout fake.key -out f.csr 2>/dev/null
openssl x509 -req -in f.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 30 -extfile <(echo "subjectAltName=DNS:$H") -out fake.pem 2>/dev/null
PYTHONUNBUFFERED=1 python3 xiaobao-car/ci/mock_real.py >> $OUT/gemini.txt 2>&1 & MOCK=$!
HASH=$(openssl x509 -subject_hash_old -in ca.pem -noout); D=/data/misc/user/0/cacerts-added
adb shell mkdir -p $D; adb push ca.pem $D/$HASH.0 >/dev/null; adb shell "chown -R system:system $D; chmod 755 $D; chmod 644 $D/$HASH.0; restorecon -R /data/misc/user/0"
adb shell "iptables -t nat -A OUTPUT -p tcp --dport 443 -j DNAT --to-destination 10.0.2.2:8443; ip6tables -A OUTPUT -p tcp --dport 443 -j REJECT"
adb shell am force-stop $X; adb install -r -g apks/$APP-x86.apk | tail -1
setp model '<string name="model">gemini-4-live<\/string>'; setp car ''; setp plain ''
prod() { local n=$1 c=$2; mkjson "$n" "$c" > real.json; local G=$(wc -l < $OUT/gemini.txt); app --ez bg true; sleep 4; svc talk; sleep 9; svc stop; sleep 3
  say "== $n"; tail -n +$((G+1)) $OUT/gemini.txt | grep -a "SETUP\|REFUSE\|READY$" >> $R; say "  設定檔裡的 plain：$(adb shell cat $P | grep plain || echo 沒有)"; }
prod "正式版1 網路正常" '{}'
prod "正式版2 連線時斷一次" '{"refuse":1}'
prod "正式版3 網路又正常了" '{}'
adb shell am force-stop $X; prod "正式版4 重新啟動小寶" '{}'
adb install -r -g apks/$APP-x86.apk | tail -1; prod "正式版5 蓋過去重新安裝（像更新）" '{}'
;;
esac
log > $OUT/log.txt; adb logcat -d -b crash > $OUT/crash.txt; say "當機紀錄：$(grep -c archiekuo $OUT/crash.txt) 筆"
kill $MOCK; true

#!/bin/bash
# 連續跑三份測試 — 作者：ArchieKUO
mkdir -p results; : > /tmp/rall.txt; : > /tmp/call.txt
for t in v38 v34 v30; do
  bash tests/car-$t-test.sh; cat results/report.txt >> /tmp/rall.txt; cat results/crash.txt >> /tmp/call.txt; rm -f results/report.txt
  adb shell rm -rf "/sdcard/Music/*"; adb shell pm clear com.archiekuo.xiaobao; pkill -f ci/mock.py; sleep 2
done
mv /tmp/rall.txt results/report.txt; mv /tmp/call.txt results/crash.txt
true

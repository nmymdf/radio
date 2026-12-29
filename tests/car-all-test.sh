#!/bin/bash
# 連續跑兩份測試 — 作者：ArchieKUO
mkdir -p results
bash tests/car-v34-test.sh; mv results/report.txt /tmp/r34.txt; cp results/crash.txt /tmp/c34.txt; adb shell rm -rf "/sdcard/Music/*"; adb shell pm clear com.archiekuo.xiaobao; pkill -f ci/mock.py; sleep 2
bash tests/car-v30-test.sh; cat results/report.txt >> /tmp/r34.txt; mv /tmp/r34.txt results/report.txt; cat /tmp/c34.txt >> results/crash.txt
true

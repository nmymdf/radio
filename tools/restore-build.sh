#!/bin/bash
# 平行測試的 workflow 在 commit a324aec。
# 做還原檔：程式照舊版一字不改，只改編號和版本名稱。作者：ArchieKUO
# restore-build.sh commit 編號 版本名稱 輸出檔 [gradle 參數…]　（在 repo 根目錄執行；要先有 xiaobao-car/app/libs/sherpa-onnx.aar）
set -e
C=$1; CODE=$2; NAME=$3; OUT=$(realpath -m "$4"); shift 4
ROOT=$(git rev-parse --show-toplevel); W=/tmp/restore-$C; mkdir -p "$(dirname "$OUT")"
[ -d $W ] || git -C "$ROOT" worktree add -q --detach $W $C
mkdir -p $W/xiaobao-car/app/libs; cp "$ROOT/xiaobao-car/app/libs/sherpa-onnx.aar" $W/xiaobao-car/app/libs/
cd $W/xiaobao-car; git checkout -q -- app/build.gradle.kts
sed -i "s/versionCode = .*/versionCode = $CODE/; s/versionName = .*/versionName = \"$NAME\"/" app/build.gradle.kts
git diff --stat | cat                 # 只能有 build.gradle.kts 兩行
gradle ${INIT:+-I $INIT} :app:assembleRelease "$@" --no-daemon -q
cp app/build/outputs/apk/release/app-release.apk "$OUT"

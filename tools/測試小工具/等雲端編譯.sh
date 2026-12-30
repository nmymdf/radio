#!/bin/bash
# 等 HEAD 的雲端工作跑完
cd /home/claude/radio; H=$(git rev-parse HEAD); sleep ${1:-60}
for i in $(seq ${2:-20}); do
  R=$(gh run list -R nmymdf/radio -L 12 --json name,headSha,status,conclusion -q ".[]|select(.headSha==\"$H\")|\"\(.name):\(.status):\(.conclusion)\"")
  if [ -n "$R" ] && ! echo "$R" | grep -qv ":completed:"; then echo "$H $R"; exit 0; fi
  sleep 15
done; echo "still running: $R"

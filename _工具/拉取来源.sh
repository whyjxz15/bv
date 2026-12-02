#!/bin/bash
# 工作区被平台重建后，一键恢复全部来源克隆到 .refs/（浅克隆，全部约 15 秒）
# 用法：bash _工具/拉取来源.sh
set -e
cd "$(dirname "$0")/.."
mkdir -p .refs
clone() { # $1=url $2=目录名 [$3=分支]
  if [ -d ".refs/$2/.git" ]; then echo "跳过 $2（已存在）"; return; fi
  if [ -n "${3:-}" ]; then git clone --depth 1 -b "$3" "$1" ".refs/$2";
  else git clone --depth 1 "$1" ".refs/$2"; fi
}
clone https://github.com/LiKPO4/bvNew          bvNew
clone https://github.com/b1ackmarket/NeoBV     NeoBV
clone https://github.com/Dcelysia/yueying      yueying
clone https://github.com/mytv-android/myBV     myBV
clone https://github.com/OTFiles/newBV         OTFiles
clone https://github.com/xmbl4399/newBV-Bangumi xmbl4399
clone https://github.com/wwwtwww/BTV           BTV
clone https://github.com/katohawk/newBV        katohawk family-tv
# mytv-android/bv 不克隆：功能全含在 myBV，按清单不移植
echo "完成：$(ls .refs | tr '\n' ' ')"

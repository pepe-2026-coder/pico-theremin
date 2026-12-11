#!/usr/bin/env bash
# 从 SVG 重新生成启动图标(1024×1024)和尺寸预览。
# 依赖 librsvg:brew install librsvg
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../.." && pwd)"
svg="$here/ic_spatial_launcher.svg"
res_dir="$root/app/src/main/res/mipmap-xxxhdpi"
preview_dir="$root/artifacts/icon"

mkdir -p "$res_dir" "$preview_dir"

rsvg-convert -w 1024 -h 1024 "$svg" -o "$res_dir/ic_spatial_launcher.png"
for size in 1024 512 192 96 48; do
  rsvg-convert -w "$size" -h "$size" "$svg" -o "$preview_dir/preview-$size.png"
done

echo "icon  -> $res_dir/ic_spatial_launcher.png"
echo "尺寸预览 -> $preview_dir/preview-{1024,512,192,96,48}.png"

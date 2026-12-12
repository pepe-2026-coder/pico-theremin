#!/usr/bin/env bash
# 重新生成启动图标与 PICO 3D 图标资源。
#
# 母版（Seedream 生成后处理，见 source/prompt.txt）：
#   source/icon-master-1024.png     2D 启动图标（1024×1024，方形）
#   source/3d/icon_3d_layer_{0,1}.png  3D 图标图层（圆形，RGBA）
#   source/3d/icon_3d_sdf_{0,1}.png    对应的高度图（内部白、边缘灰）
#
# 没有位图母版时，回退到旧的矢量图标 ic_spatial_launcher.svg（需要 librsvg）。
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../.." && pwd)"
src="$here/source"
res_dir="$root/app/src/main/res/mipmap-xxxhdpi"
drawable_dir="$root/app/src/main/res/drawable"
preview_dir="$root/artifacts/icon"

mkdir -p "$res_dir" "$drawable_dir" "$preview_dir"

if [ -f "$src/icon-master-1024.png" ]; then
  cp "$src/icon-master-1024.png" "$res_dir/ic_spatial_launcher.png"
  master="$src/icon-master-1024.png"
  echo "icon  -> $res_dir/ic_spatial_launcher.png (from Seedream master)"
else
  svg="$here/ic_spatial_launcher.svg"
  command -v rsvg-convert >/dev/null || { echo "need rsvg-convert (brew install librsvg)"; exit 1; }
  rsvg-convert -w 1024 -h 1024 "$svg" -o "$res_dir/ic_spatial_launcher.png"
  master="$res_dir/ic_spatial_launcher.png"
  echo "icon  -> $res_dir/ic_spatial_launcher.png (from SVG)"
fi

if [ -d "$src/3d" ]; then
  for n in layer_0 layer_1 sdf_0 sdf_1; do
    cp "$src/3d/icon_3d_$n.png" "$drawable_dir/icon_3d_$n.png"
  done
  echo "3d    -> $drawable_dir/icon_3d_{layer_0,layer_1,sdf_0,sdf_1}.png"
fi

for size in 1024 512 192 96 48; do
  sips -z "$size" "$size" "$master" --out "$preview_dir/preview-$size.png" >/dev/null
done
echo "尺寸预览 -> $preview_dir/preview-{1024,512,192,96,48}.png"

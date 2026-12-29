#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PY'
import json, pathlib
root=pathlib.Path("ios/Assets.xcassets")
root.mkdir(parents=True,exist_ok=True)
(root/"Contents.json").write_text(json.dumps({"info":{"author":"xcode","version":1}}))
for folder,images in [
    ("AppIcon.appiconset",[{"filename":"icon.png","idiom":"universal","platform":"ios","size":"1024x1024"}]),
    ("Brand.imageset",[{"filename":"icon.png","idiom":"universal","scale":"1x"}]),
    ("BrandMono.imageset",[{"filename":"icon.png","idiom":"universal","scale":"1x"}])]:
    d=root/folder
    d.mkdir(exist_ok=True)
    (d/"Contents.json").write_text(json.dumps({"images":images,"info":{"author":"xcode","version":1}}))
PY
# Los PNG salen de los vectores de Android y van guardados: así la Mac no tiene que compilar librsvg.
cp ios/icons/app.png ios/Assets.xcassets/AppIcon.appiconset/icon.png
sips -s format jpeg ios/Assets.xcassets/AppIcon.appiconset/icon.png --out ios/icon-opaque.jpg >/dev/null
sips -s format png ios/icon-opaque.jpg --out ios/Assets.xcassets/AppIcon.appiconset/icon.png >/dev/null
cp ios/Assets.xcassets/AppIcon.appiconset/icon.png ios/Assets.xcassets/Brand.imageset/icon.png
cp ios/icons/mono.png ios/Assets.xcassets/BrandMono.imageset/icon.png
(cd ios && xcodegen generate)

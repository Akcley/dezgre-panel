#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PY'
import json, pathlib
root=pathlib.Path("ios/Assets.xcassets")
root.mkdir(parents=True,exist_ok=True)
(root/"Contents.json").write_text(json.dumps({"info":{"author":"xcode","version":1}}))
for folder,images in [
    ("AppIcon.appiconset",[{"filename":"icon.png","idiom":"universal","platform":"ios","size":"1024x1024"},
                          {"filename":"dark.png","idiom":"universal","platform":"ios","size":"1024x1024","appearances":[{"appearance":"luminosity","value":"dark"}]}]),
    ("Brand.imageset",[{"filename":"icon.png","idiom":"universal","scale":"1x"}]),
    ("BrandMono.imageset",[{"filename":"icon.png","idiom":"universal","scale":"1x"}])]:
    d=root/folder
    d.mkdir(exist_ok=True)
    (d/"Contents.json").write_text(json.dumps({"images":images,"info":{"author":"xcode","version":1}}))
# Íconos que se pueden elegir desde la app, cada uno con su versión para íconos oscuros del iPhone.
base={"filename":"icon.png","idiom":"universal","platform":"ios","size":"1024x1024"}
night=dict(base,filename="dark.png",appearances=[{"appearance":"luminosity","value":"dark"}])
for name,light,dark in [("AppIconClaro","claro","claro"),("AppIconOscuro","oscuro","oscuro"),("AppIconAuto","claro","oscuro")]:
    d=root/(name+".appiconset")
    d.mkdir(exist_ok=True)
    (d/"Contents.json").write_text(json.dumps({"images":[base,night],"info":{"author":"xcode","version":1}}))
    (d/"icon.png").write_bytes(pathlib.Path("ios/icons/%s.png"%light).read_bytes())
    (d/"dark.png").write_bytes(pathlib.Path("ios/icons/%s.png"%dark).read_bytes())
# El original como opción aparte, igual que el ícono principal.
night_original=dict(base,filename="dark.png",appearances=[{"appearance":"luminosity","value":"dark"}])
d=root/"AppIconOriginal.appiconset"
d.mkdir(exist_ok=True)
# Con versión oscura igual a la clara: si no, el iPhone en modo oscuro lo pinta de negro por su cuenta.
(d/"Contents.json").write_text(json.dumps({"images":[base,night_original],"info":{"author":"xcode","version":1}}))
PY
# Los PNG salen de los vectores de Android y van guardados: así la Mac no tiene que compilar librsvg.
cp ios/icons/app.png ios/Assets.xcassets/AppIcon.appiconset/icon.png
sips -s format jpeg ios/Assets.xcassets/AppIcon.appiconset/icon.png --out ios/icon-opaque.jpg >/dev/null
sips -s format png ios/icon-opaque.jpg --out ios/Assets.xcassets/AppIcon.appiconset/icon.png >/dev/null
cp ios/Assets.xcassets/AppIcon.appiconset/icon.png ios/Assets.xcassets/AppIconOriginal.appiconset/icon.png
cp ios/Assets.xcassets/AppIcon.appiconset/icon.png ios/Assets.xcassets/AppIcon.appiconset/dark.png
cp ios/Assets.xcassets/AppIcon.appiconset/icon.png ios/Assets.xcassets/AppIconOriginal.appiconset/dark.png
cp ios/Assets.xcassets/AppIcon.appiconset/icon.png ios/Assets.xcassets/Brand.imageset/icon.png
cp ios/icons/mono.png ios/Assets.xcassets/BrandMono.imageset/icon.png
(cd ios && xcodegen generate)

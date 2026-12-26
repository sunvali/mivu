#!/bin/zsh
# Rebuilds Pip's model and still pictures, or draws gestures: see README.md beside this file.
set -e
cd "${0:A:h}"
root=../../../../..
app=$root/ios/Mivu
design=$app/Design
tool=$(mktemp -d)/pip
swiftc -O $design/{PipFigure,PipGesture,PipMotion,PipGestureLibrary,PipRenderer}.swift main.swift -module-name pip -o $tool
if [[ $1 == strip ]]; then $tool $app "${@:2}"; exit; fi
android() { # Android's own copies; it never reads anything under ios/
  local assets=$root/android/app/src/main/assets/pip res=$root/android/app/src/main/res
  mkdir -p $root/fixtures/pip-live
  $tool $app android $assets $res $root/fixtures/pip-live/motion.json
  for png in $res/drawable*-nodpi/pip_live_*.png; do cwebp -quiet -q 90 -alpha_q 100 $png -o ${png:r}.webp && rm $png; done
}
if [[ $1 == android ]]; then android; exit; fi
$tool $app bones
$root/.venv/bin/python model.py
mv pip.mesh $app/Resources/Characters/pip/pip.mesh
$tool $app stills
android

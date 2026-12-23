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
$tool $app bones
$root/.venv/bin/python model.py
mv pip.mesh $app/Resources/Characters/pip/pip.mesh
$tool $app stills

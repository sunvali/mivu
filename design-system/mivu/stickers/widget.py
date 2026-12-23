"""Copies six stickers into the iOS widget catalog and the Android drawables as Pip's moods: stills as exported, one frame of each animated one.

Usage: .venv/bin/python design-system/mivu/stickers/widget.py
"""
import json
import re
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
CATALOG = HERE.parents[2] / "ios/MivuWidgets/Assets.xcassets"
ANDROID = HERE.parents[2] / "android/app/src/main/res/drawable-nodpi"
# Image set -> (sticker, frame): the wave at its widest, the cheer standing tall, the first z's.
MOODS = {"PipHello": ("hi", 4), "PipHungry": ("hungry", 0), "PipYum": ("yum", 0),
         "PipProud": ("you-got-it", 0), "PipGoodNight": ("good-night", 0), "PipContent": ("ok", 0)}

for name, (sticker, frame) in MOODS.items():
    folder = CATALOG / f"{name}.imageset"
    folder.mkdir(exist_ok=True)
    image = Image.open(HERE / "exports/imessage" / f"{sticker}.png")
    image.seek(frame)
    image = image.convert("RGBA")
    image.save(folder / "pip.png", optimize=True)
    # PipHello -> pip_hello, PipGoodNight -> pip_good_night
    image.save(ANDROID / (re.sub(r"(?<!^)([A-Z])", r"_\1", name).lower() + ".png"), optimize=True)
    (folder / "Contents.json").write_text(json.dumps(
        {"images": [{"filename": "pip.png", "idiom": "universal"}], "info": {"author": "xcode", "version": 1}}, indent=2) + "\n")

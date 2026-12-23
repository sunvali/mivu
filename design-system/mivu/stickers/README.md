# Pip stickers

Twelve text-free Pip stickers (nine still, three animated) for WhatsApp, iMessage and
anywhere else. Design: [spec](../../../docs/superpowers/specs/2026-11-15-pip-stickers-design.md).

The stickers show the layered vector Pip the iOS app used until December 2026. The exporter that drew their frames
(`PipStickerCatalog.swift`, `PipStickerExportTests.swift`) went with that rig and is in git history. `pack.py` still takes any
folder of frames, `<id>/0000.png` onwards.

## Rebuild from frames

```sh
.venv/bin/python design-system/mivu/stickers/pack.py build/pip-stickers/frames design-system/mivu/stickers/exports
.venv/bin/python design-system/mivu/stickers/check.py design-system/mivu/stickers/exports
.venv/bin/python design-system/mivu/stickers/sync.py   # copies the exports into both apps and the Messages pack; --check reports drift
```

`pack.py` needs `pillow`, `numpy` and `opencv-python-headless` in the repo `.venv`.
Tests: `.venv/bin/python design-system/mivu/stickers/test_pack.py` (synthetic images only).

## Exports

| Folder | What | Use |
|---|---|---|
| `exports/whatsapp/still/` | 512 px WebP stills, `tray.png`, `contents.json` | WhatsApp pack *Pip* |
| `exports/whatsapp/animated/` | 512 px animated WebP, `tray.png`, `contents.json` | WhatsApp pack *Pip moves* (WhatsApp keeps still and animated packs apart) |
| `exports/imessage/` | 408 px PNG (stills) and APNG (animated, `.png`) | a Messages sticker pack |
| `exports/png/`, `exports/gif/` | 512 px PNG stills, GIF animations | anywhere else |

Every sticker gets a 14 px white die-cut outline (at the rig's 512 artboard) and a 16 px
margin. An animated sticker uses one crop for all its frames. If a file goes over a size
limit, `pack.py` first lowers the quality and then drops every other frame.

## In the apps

Design: [spec](../../../docs/superpowers/specs/2026-11-15-pip-stickers-in-app-design.md).
`sync.py` copies the exports into the iOS app, the Messages pack and the Android app (and
writes the Messages VoiceOver labels); `sync.py --check` fails on drift, and `test_pack.py`
runs that check, so a stale copy fails the test.

| Owner | What |
|---|---|
| `ios/Mivu/Stickers/PipStickers.swift` | sticker catalogue and share items |
| `ios/Mivu/Stickers/PipStickerSheet.swift` | Settings sheet |
| `ios/MivuStickers/`, `ios/Config/Stickers.xcconfig`, `ios/Config/Stickers-Info.plist` | `MivuStickers` Messages extension target |
| `ios/MivuWidgets/Assets.xcassets/Pip*.imageset`, `ios/Shared/PipMood.swift` | six stickers as Pip's moods on the Home Screen widgets, with Android's copies in `android/app/src/main/res/drawable-nodpi/pip_*.png`, copied by `widget.py` (run it after a rebuild; `sync.py` does not cover them) |
| `android/app/src/main/java/com/yakov103/mivu/stickers/PipStickers.kt` | sticker catalogue |
| `android/app/src/main/java/com/yakov103/mivu/stickers/PipStickerProvider.kt` | WhatsApp sticker content provider |
| `android/app/src/main/java/com/yakov103/mivu/ui/settings/PipStickerSheet.kt` | Settings sheet |

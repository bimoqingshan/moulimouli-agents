# MouliMouli Desktop Brand Assets

The supplied light PNG (white mark) is used to generate platform icons. The
black-mark transparent logo is retained for future light-surface UI use.

On macOS, regenerate the checked-in packaging outputs with:

```sh
swift apps/desktop/scripts/generate-brand-icons.swift
```

This writes `build/icon.png`, `build/icon.ico`, `build/icon.icns`,
`build/icon-dock.png`, and the 1x and 2x templates in `build/tray/mac/`.
macOS tints the menu bar templates against the system appearance.
The generator uses AppKit and `/usr/bin/iconutil`; it
must be run on macOS. Packaging consumes those committed outputs on all build
hosts, so CI does not need Swift or macOS-only conversion tools.

## Mouli desktop pet

`render-mouli-pet.py` defines Mouli's character, poses, and props. The pocket
robot's ceramic shell follows the Mouli mark's curled tips, center dip, and
arch between its feet. With Blender 5.3 and FFmpeg installed, regenerate the
transparent WebM loops and PNGs from the repository root:

```sh
blender -b --python-exit-code 1 --python apps/desktop/branding/render-mouli-pet.py
```

Pass an action name after `--` to render a single asset, for example `-- typing`,
or pass `-- bubbles` to render the seasonal decorations. `mouli-pet-idle.png` is
the generated opening pose. Desktop ships the checked-in assets under
`build/pet/` and keeps their existing names for action and config compatibility.
Neither Blender nor FFmpeg is needed at build or runtime.

## Mouli expert avatars

The nine portraits in `../src/renderer/public/agent-team-avatars/` are the
avatar picker catalog. The preset-agent plugin ships copies of `master`,
`researcher`, and `auditor` under the same names, and copies of `executor`
and `architect` as `developer` and `business`. The design plugin ships its
own `agent/agents/designer.webp`. Keep the catalog filenames and order stable
so existing avatar selections still resolve.

The portraits use a centered, matte ceramic Mouli with the mark's curled tips,
cream face, and dark pill eyes. Each role has a distinct color and a small
prop that stays visible when cropped to a circle. Export 384 × 384 WebP files.

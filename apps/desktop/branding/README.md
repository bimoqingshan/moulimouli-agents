# MouliMouli Desktop Brand Assets

The supplied light PNG (white mark) is used to generate platform icons. The
black-mark transparent logo is retained for future light-surface UI use.

On macOS, regenerate the checked-in packaging outputs with:

```sh
swift apps/desktop/scripts/generate-brand-icons.swift
```

This writes `build/icon.png`, `build/icon.ico`, `build/icon.icns`, and
`build/icon-dock.png`. The generator uses AppKit and `/usr/bin/iconutil`; it
must be run on macOS. Packaging consumes those committed outputs on all build
hosts, so CI does not need Swift or macOS-only conversion tools.

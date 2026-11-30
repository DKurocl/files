# :family, the look of every owner app

One Android library: theme (`FamilyTheme`, Google Sans Flex, wallpaper colours, `Surfaces`), the page
(`PageScaffold`, `FamilyTopBar`), rows and switches (`FamilyRow`, `SwitchRow`, `PixelSwitch`,
`MainSwitchBar`, `ChoicePage`, `AccentDisc`, `EntryIcon`), choices (`FamilyChip`, `ConnectedChoice`),
the bottom bar (`FamilyNavBar`) with icons that morph (`MorphSymbol`, `MorphIcons`), the main action
(`FamilyFab`), symbols (`Symbol`, `Glyph`), numbers (`RollingNumber`), haptics (`Haptics`), the start
(`SplashHandoff`). The rules for using them are in `docs/FAMILY-STYLE.md`.

- Use it as is. If something is missing, add it here and to the Design Lab (`examples/design-lab`), then use it.
- Icons: `tools/glyphs.txt` lists the static symbols; `python3 tools/symbols.py <rounded.ttf>` rebuilds
  the font and `Glyphs.kt`. `tools/morph_data.py` rebuilds `MorphGlyphData.kt` (the contours of the
  icons that morph). Both read Google's Material Symbols Rounded variable font.
- A new bottom-bar icon needs a hand-made gesture in `MorphIcons.gestures`; until it has one it uses
  the scatter fallback, and that is not released.
- Tests: `MorphFilmTest` checks every icon gesture returns to rest and renders a film strip;
  `NavFilmTest` renders the bar mid-switch. Look at them after any change.
- Existing apps: `python3 scripts/sync_family.py <repo>` copies this module over theirs.

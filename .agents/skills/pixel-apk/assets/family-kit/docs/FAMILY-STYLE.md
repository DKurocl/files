# One family: how every owner app looks and moves

Source of truth for Music, Earbuds, VPN, TV, Books, Torrents, Battery, Files, Tools, Alerts, PC and
every later app. It comes from the owner's own verdicts (Design Lab, 2026-11-30) and from what
Android 17's Settings and Google's apps actually do. Where Android has no such thing, the app does
not invent one. Each situation below has exactly one answer; "it depends" is written out as a scenario.

Code for all of it is in the `:family` module (skill `pixel-apk`, `assets/family-kit`). Use the
module; never write a second version of a row, a switch, a bar or an icon.

## 1. Foundations

- **Type**: Google Sans Flex, standard cut (ROND 0), the same in every app (`familyTypography`).
  Body 16 / 14 / 12 (Material scale). Page titles 28 sp **Medium**, never large collapsing titles.
- **Colour**: only the wallpaper's Material You roles. Never recolour from album art or a brand colour.
- **Surfaces** (`Surfaces`): dark: page `surfaceContainerLow`, rows and cards `surfaceContainerHighest`,
  controls on rows `surfaceContainerHigh`. Light: page `surfaceContainer`, rows `surfaceBright`,
  controls `surfaceContainerHighest`. Layers are told apart by tone only: no shadows, except a floating
  bar or card (3 to 4 dp).
- **Shape and space**: page gutter 16 dp; rows in a group 2 dp apart; group outer corners 28 dp, inner
  corners 4 dp; row minimum height 72 dp; covers 16 dp radius.
- **Icons**: Material Symbols Rounded, wght 400, FILL 0 at rest and FILL 1 when chosen or on.
- **No idle animation.** Everything moves because the user did something; nothing loops. In Battery
  Saver decoration snaps (`LocalPowerSave`).

## 2. Every page: one top bar

`FamilyTopBar` / `PageScaffold`. Left-aligned title; a round tonal back button on every page that is
not a root page (none on roots); actions in the same tonal circles, 8 dp apart; the overflow menu
may be a bare icon. Same height, sizes, type and tones on every screen; the bar never changes size
while the page scrolls. Predictive Back works through the page's BackHandler.
Not used: large titles under the bar, centred titles, bare back arrows, different title sizes.

## 3. Settings: the hierarchy decides the icon

| Where the row is | Icon | Component |
|---|---|---|
| Top level of an app's settings or a home of sections (Display, Battery, Storage, Network) | Filled symbol in a **coloured disc** of a fixed Settings hue, 40 dp | `FamilyRow(leading = AccentDisc(..))` |
| An entry that opens a deeper page (inside Network: Internet, Hotspot) | A bare **light-grey icon**, no container, no colour | `FamilyRow(leading = EntryIcon(..))` |
| A setting itself (a switch, a choice) | **No icon** | `FamilyRow` |

- A row is a title and at most **one grey summary line**. A value is never shown on the right side.
  To change it the user opens a page. No chevrons.
- A press is the system ripple and nothing else; rows never change shape.
- Groups: `FamilyGroup` with a primary-colour small title (`GroupTitle`), rows 2 dp apart.

## 4. Choosing: the scenario picks the control

| Situation | Control |
|---|---|
| On or off | `SwitchRow` (Pixel switch: check when on, cross when off, always on the row's vertical centre) |
| The one on/off a whole page depends on | `MainSwitchBar` at the top of that page |
| One of a few options in settings | A row whose summary is the current option; tapping opens **its own page of radio rows** (`ChoicePage`). Picking only marks it; the page closes with Back, never by itself |
| A list of options in a dialog in the middle of the screen | Avoid; the owner dislikes it. Only for a rare confirmation with 2 choices |
| A mode of the content being viewed (Today, Week, Month; 2 to 4 short labels) | Connected button group (`ConnectedChoice`, M3 Expressive) |
| A filter of a feed or a mood (any number, may scroll) | `FamilyChip`: a pill that squares when chosen; symbols play their gesture (`MotionSymbol` / `MorphSymbol`) |
| A number | A slider on its own page, with the number rolling above it (`RollingNumber`) |
| Search | A filled pill search field, with a mic when voice is supported |

## 5. Navigation

- **Bottom bar** (`FamilyNavBar`), 3 to 5 destinations, full width or floating (`floating = true`) by
  the app's choice, the same in every screen of the app. Behaviour, exactly as the updated Google Play bar:
  a press starts a translucent neutral ripple in the pill's shape from the touch point over a grey underlay;
  icon and label change colour at once; the coloured indicator grows from the centre over the underlay,
  which fades; the previous pill shrinks into its centre and goes; pills never slide; text and icon
  centres stay still; 300 to 400 ms; interruptible, no jumps when tabs are switched quickly.
- **Tab icons morph** (`MorphSymbol`): each icon changes between outline and filled and plays **its own**
  gesture on both choosing and releasing (Apps' dots close in, merge and spread; the lens squeezes along
  its diagonal and opens; the book turns its page and its lines slide in). Never one shared scale
  animation and never a plain cross-fade. A new tab icon gets a hand-made gesture in `MorphIcons` before
  release; the scatter fallback is only a stop-gap and a test lists icons that still use it.
- **Transitions**: between tabs, fade through with a small scale; deeper into a hierarchy, shared axis X
  (30 dp and a fade) with Predictive Back going the other way.

## 6. Buttons and the main action

- Buttons are the Expressive ones (`ButtonDefaults.shapes()`): round, squaring a little while pressed.
  Primary filled, secondary tonal, third outlined, low text. A button with an icon is 52 dp tall.
- **FAB** (`FamilyFab`): only on a page with one clear main action. Extended, icon and a short word, bottom
  right above the bar or the mini player. It collapses to the icon while the page scrolls down and
  expands when it scrolls up. Never over content or other controls. No main action: no FAB. Never a
  Large FAB.

## 7. Lists, shelves, players

- Cover radius 16 dp. A song row: 52 dp cover, title (titleSmall), artist (bodySmall, grey), more button.
- A shelf shows about **2.4 cards** (the next one peeks): card width = (width - 16 - 12) / 2.4, 12 dp apart.
- A section header: title with a chevron; tapping it opens the full list.
- A card or tile under the finger dips in fast and returns with one soft, small overshoot (`cardPress`).
- Mini player: a floating card with the cover on the left. Seek bar: wavy while playing, flat when paused.
  Transport: a big tonal play, other buttons plain.

## 8. Progress and loading: each in its own situation

| Situation | Indicator |
|---|---|
| Playback position | Wavy linear (flat when paused) |
| A file operation, a download | Flat linear with round ends (also in the notification) |
| A page or screen is loading | The M3E loading shape, centred |
| A button is busy | Small circular |
| A list is loading | Static skeleton rows, never pulsing |

## 9. Dialogs, sheets, empty states

- **No bottom sheets.** Use a full-screen page (it has the top bar and Back). Dialogs only for a short
  confirmation or one input: corner 28 dp.
- An empty page: a cookie shape with a symbol, a title, one line, one action.

## 10. Motion

- Moves between places: the expressive default spatial spring. A press on an icon: it presses in,
  the fill and weight change (`Symbol`). Add or remove in a list: a stiff spring (differences were not
  noticed). Numbers roll digit by digit, tight (`RollingNumber`, spacing -2 %).
- The start: the launcher icon plays its gesture, then the icon settles and the whole splash fades on the
  RenderThread while the page fades up (`SplashHandoff`). Nothing flies across the screen.
- Haptics: the family vocabulary (`Haptics`): tick for a choice, toggle on/off, confirm, like, play, pause.

## 11. Never

Material default switches; large or centred titles; value text on the right of a row; chevrons in
settings; inline radio groups or dropdowns for settings; bottom sheets; coloured discs below the top
level; one shared animation for all tab icons; shapes that change under a pressed row; shadows for
layers; any animation that loops while nothing happens.

## 12. Still open (owner to decide)

Settings search placement; snackbars versus rows' own notes; widgets and Quick Settings tiles in the kit;
page transition between tabs (fade through chosen provisionally); container transform for cards.

## 13. How a new screen is checked

1. It is built from `:family` parts only.
2. A design gallery render of it (light, dark, 200 % font) is looked at and attached to the report.
3. Anything the kit does not have is added to the kit and the Lab first, then used.

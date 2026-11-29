# Files: build plan

Build in this order. Do not start a milestone until the previous one's checks pass in CI. Each
milestone ends with a commit; the release happens once, at M8. What the app is: [SPEC.md](SPEC.md).

## Architecture

| Module | Kind | Holds |
|---|---|---|
| `:core:model` | pure Kotlin (JVM) | paths, natural sort, conflict rules, batch rename patterns, duplicate grouping, category rules |
| `:core:fs` | Android library | one `FileSystem` interface with implementations: local (java.io/NIO), Shizuku (AIDL UserService), SAF, SMB, SFTP, WebDAV |
| `:core:archive` | Android library | zip, 7z, tar family (commons-compress, xz), RAR read (libarchive JNI) |
| `:core:ops` | Android library | operation queue, foreground service, trash, progress |
| `:core:apps` | Android library | Shizuku shell commands for the Apps section, protected list |
| `:app` | application | Compose UI, previews, settings |

Rules: screens only see `FileSystem` and `Operation`; only `:core:fs` and `:core:apps` touch Shizuku;
every `FileSystem` passes the same contract test suite.

## M0. Scaffold and delivery

- Copy the pixel-apk skill from DKurocl/pixel-apk into `.agents/skills/pixel-apk/`, scaffold with
  `new_app.py`, package `ua.olex.files`, the modules above, the owner's pins.
- Family parts from DKurocl/music (fonts, symbols, theme, Family.kt, splash handoff).
- CI: build, tests, lint, R8 release, owner-key signing and certificate check, publish `files-v<versionCode>`.
- Done when: CI publishes a signed APK of an empty family-style screen.

## M1. Model and local file system

- Natural sort, conflict rules, batch rename, categories, duplicate grouping: JVM tests with tables.
- Local `FileSystem` and the shared contract suite (list, stat, read, write, rename, delete,
  Cyrillic and Japanese names, long paths, symlinks, permission errors).
- Done when: the suite passes for local on Robolectric.

## M2. Browse

- All-files permission flow, Browse home, folder list and grid, sort, hidden files, breadcrumb,
  selection, thumbnails for visible rows, quick preview, open with, share.
- Design gallery renders, light, dark, 200% font, reviewed by eye.
- Done when: renders exist and UI tests (open folder, select, preview) pass.

## M3. Operations and trash

- Queue and `dataSync` foreground service with progress, pause, cancel, conflicts; same-volume
  rename; cross-volume copy-verify-delete; trash (system and own); properties and hashes.
- Emulator tests: copy 500 small files and one 1 GB file with pause and resume; cancel halfway
  leaves no partial file; conflict "Keep both" names `name (2).ext`.
- After the last operation: `dumpsys activity services ua.olex.files` shows no service within 5 s.
- Done when: those pass in CI.

## M4. Archives

- zip, 7z, tar family read and write, RAR read, passwords. Fixtures checked in under `testdata/`.
- Done when: every fixture lists and extracts byte-exact.

## M5. Shizuku

- UserService, `Android/data` and `obb` through the contract suite (fake binder in tests), the
  "Shizuku missing" and "not running" states.
- Done when: the contract suite passes against the fake and the states render.

## M6. Network

- SMB, SFTP, WebDAV `FileSystem`s, encrypted credentials, add-place sheet.
- Contract suite against local test servers in CI (Samba and OpenSSH containers or JVM servers).
- Done when: the suite passes for all three.

## M7. Search, Storage, Apps

- Search with filters; Storage page with categories, largest, duplicates, old downloads, empty
  folders, installed APKs.
- Apps section with every action of SPEC 6 and the protected list, with unit tests for the
  command builder and the protected list.
- Done when: tests pass and renders are reviewed.

## M8. Polish and release

- Accessibility, two-pane layout, baseline profile, cold start measured, lint clean, no TODO or
  placeholder text.
- Release `files-v<versionCode>`.
- Report in Ukrainian: Перевірено, Лише на папері, Не вдалося, with the M3 measurements.

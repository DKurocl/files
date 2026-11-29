# Files: product and design spec

The owner's file manager for his Pixel 10 Pro XL, replacing Files by Google.
This file says what the app is. [PLAN.md](PLAN.md) says in what order to build it and how each step
is proven.

UI text is English. Never put U+2013 or U+2014 in any file, string or commit message; use a plain
hyphen.

## 1. Product

Files shows and manages everything on the phone and on the owner's computers: every folder
including Android/data, network shares, archives, USB drives. It finds what takes space and frees
it. A second section, Apps, manages installed apps through Shizuku. It runs nothing in the
background except a copy or move the owner started.

- Name **Files**, package `ua.olex.files`, repository `DKurocl/files`. (The owner may disable
  Files by Google; the launcher label stays "Files".)
- minSdk and targetSdk per the pixel-apk skill, arm64-v8a only.
- Releases `files-v<versionCode>`, signed with the owner key, Obtainium (`^files-`).
- No analytics, accounts, backend or ads. Network only for shares the owner adds.

## 2. Access

| Area | How |
|---|---|
| Shared storage | `MANAGE_EXTERNAL_STORAGE` ("All files access"), asked on first start with one clear screen. |
| `Android/data`, `Android/obb` | Shizuku: a `UserService` running as shell serves list, read, write, delete, rename over AIDL. Without Shizuku these folders show one row explaining how to enable it. |
| USB drives, SD | Storage volumes; SAF tree access when the volume needs it. |
| Network | SMB 2/3 (smbj), SFTP (sshj), WebDAV (OkHttp). Credentials in Android Keystore-encrypted storage, excluded from backup. |
| Install APK | `REQUEST_INSTALL_PACKAGES`, PackageInstaller session (also split APK sets: .apks, .apkm, .xapk). |
| Apps section | Shizuku (`pm`, `appops`, `cmd package`) plus `QUERY_ALL_PACKAGES`. |

## 3. Browsing

- List and grid, sort by name, date, size, type; folders first; natural number order ("2" before "10").
- Breadcrumb path bar; tap a segment to jump, long press to copy the path.
- Selection with long press, then drag to extend; select all, invert.
- Hidden files toggle (dotfiles), remembered.
- Thumbnails for images, video frames, audio covers, APK icons, PDF first page; cached and
  generated only for rows on screen.
- Quick preview without leaving: images (zoom), text and code (monospace, up to 5 MB), PDF
  (`PdfRenderer`), audio snippet, video (Media3), archive listing.
- Open with: the system chooser through FileProvider; remember a default per type only if the owner asks.
- Two panes side by side in landscape and on wide windows; copy and move between them by drag.
- Bookmarks (pinned folders on Home), Recent (MediaStore, last 30 days), Downloads, Screenshots shortcuts.

## 4. Operations

- Copy, move, rename (single and batch with a pattern and counter), delete, compress, extract,
  new folder, new text file, share, properties (size of folders computed on request, dates,
  MD5 and SHA-256 on request).
- Long operations run in a `dataSync` foreground service with one notification: progress, speed,
  time left, Pause, Cancel. They survive leaving the app. Conflicts ask once: Replace, Keep both,
  Skip, with "for all".
- Moves within one volume are renames (instant); across volumes copy, verify size, then delete.
- **Trash**: media goes to the system trash (`MediaStore.createTrashRequest`); other files to
  `.Trash-files` on the same volume with an index; restore and empty; items older than 30 days are
  removed when Files next opens (no background job).
- Archives: zip and 7z read and write, tar/gz/xz/bz2 read and write, RAR (4 and 5) read.
  Use pure-JVM libraries where they exist (commons-compress, xz); RAR5 needs libarchive through
  JNI built in CI. Encrypted zip and 7z with a password prompt.

## 5. Find and free space

- **Search**: by name across all storage, live as you type; filters for type, size, date. Uses
  MediaStore for indexed media and a walk with an in-memory cache for the rest; no background index.
- **Storage**: a page that shows the volume as a bar by category (images, video, audio,
  documents, APKs, archives, apps, other), then the largest folders and files, duplicates (same
  size, then same hash), old downloads, empty folders, APKs already installed. Each list has
  "Select all" and goes to Trash.

## 6. Apps (Shizuku)

- List of apps (user, system, disabled), size, last used (`PACKAGE_USAGE_STATS` if granted).
- Per app: open, app info, force stop, disable / enable (`pm disable-user`), restrict background
  (`appops RUN_ANY_IN_BACKGROUND ignore`), clear cache, uninstall (user apps; for system apps
  "uninstall for this user" with a clear warning), back up the APK set to `Download/APKs/`.
- Permissions overview: every app that holds a given permission, grouped by permission.
- A protected list: packages that must never be disabled (System UI, Settings, Phone, Google Play
  services or microG, the launcher, Shizuku itself, input method in use). They show the action
  greyed with the reason.

## 7. Screens and design

Bottom navigation: **Browse**, **Search**, **Storage**, **Apps**. Settings from the Browse header.
Browse home: volumes (internal, USB, SD), bookmarks, network places, Recent, Trash.

Exactly the family style in [docs/FAMILY-STYLE.md](docs/FAMILY-STYLE.md). Reuse DKurocl/music code:
`Family.kt`, `Symbols.kt`, `MotionGlyph.kt`, `Theme.kt`, `SplashHandoff.kt`, haptics. File type
icons are Material Symbols in a tinted rounded square per type.

Every state designed: no permission yet, Shizuku missing or not running, empty folder, share
unreachable, operation failed halfway (what was done, what was not), disk full.

## 8. Battery rules

Nothing runs in the background except an operation the owner started. No periodic jobs, no
FileObserver left running, no network when no share is open. Thumbnail and size work stops when
the screen leaves.

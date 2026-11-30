# Instructions for coding agents

1. Read [SPEC.md](SPEC.md) (what to build) and [PLAN.md](PLAN.md) (order and proof) in full before writing code.
2. Follow the owner's pixel-apk skill for pins, signing, CI and Obtainium delivery. Its canonical copy is in the repository `DKurocl/pixel-apk` under `.agents/skills/pixel-apk/`. Copy it into this repository at the same path in M0 and keep it in sync. Where the skill and SPEC.md disagree on build or delivery, the skill wins; on product and design, SPEC.md wins.
3. Look and motion follow [docs/FAMILY-STYLE.md](docs/FAMILY-STYLE.md): hard scenarios, one answer per situation, shared with every owner app. Scaffold with the skill's `new_app.py`: it copies the `:family` kit (theme, top bar, rows, switches, the bottom bar with morphing icons, FAB, haptics, splash handoff) into the repo. Build every screen from it; never write a second version of a part. If a part is missing, add it to the kit first (and tell the owner), then use it. Every screen goes into `GalleryTest`; look at the gallery sheet CI publishes before reporting done.
4. The owner's phone is a Pixel 10 Pro XL on the newest Android.
5. Reply to the owner in Ukrainian. App UI is English. Never write U+2013 or U+2014 anywhere.
6. Commits are authored by the owner's identity configured in the environment; do not add other identities.
7. Never claim a check passed unless CI or an emulator run shows it. Never fabricate goldens, baseline profiles, measurements or screenshots. Report what was not run.
8. Ship complete features only: no placeholders, no TODOs, no partial screens. If something in SPEC.md cannot be built, stop and say why instead of shipping a stub.

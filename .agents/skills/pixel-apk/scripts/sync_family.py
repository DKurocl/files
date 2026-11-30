"""Brings an app repository's :family module up to date with the skill's kit, so one fix reaches every app.

    python3 scripts/sync_family.py <repo root>

Overwrites <root>/family (src, tools, build.gradle.kts, docs) and <root>/docs/FAMILY-STYLE.md with the
kit from assets/family-kit, and prints every file that changed. App code is never touched; if the kit's
API changed, the app's compile error says where to follow.
"""
import filecmp
import shutil
import sys
from pathlib import Path

kit = Path(__file__).resolve().parent.parent / "assets" / "family-kit"
root = Path(sys.argv[1]).resolve()
if not (root / "settings.gradle.kts").exists():
    sys.exit("Not an app repository root (no settings.gradle.kts)")
changed = []
for src in sorted(p for p in kit.rglob("*") if p.is_file()):
    dst = root / "family" / src.relative_to(kit)
    if not dst.exists() or not filecmp.cmp(src, dst, shallow=False):
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        changed.append(str(dst.relative_to(root)))
(root / "docs").mkdir(exist_ok=True)
rules = root / "docs" / "FAMILY-STYLE.md"
if not rules.exists() or not filecmp.cmp(kit / "docs" / "FAMILY-STYLE.md", rules, shallow=False):
    shutil.copy2(kit / "docs" / "FAMILY-STYLE.md", rules)
    changed.append("docs/FAMILY-STYLE.md")
print("\n".join(changed) if changed else "Already up to date")

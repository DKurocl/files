"""Builds the archive fixtures under testdata/archives from one deterministic source tree.

    python3 scripts/make_archive_fixtures.py <rar 7 binary> <rar 6.24 binary> [out dir]

Needs py7zr and pyzipper (pip) and the `zip`, `tar`, `xz`, `bzip2` tools. The RAR files come from
the vendor's trial `rar` (only used here, to make fixtures; the app never contains it): version 7.x
writes RAR5, and RAR4 needs version 6.24, the last one that can write it.
The result is committed: tests never rebuild it. expected.json lists every file of the tree with its
size and SHA-256, so a test can prove an extraction is byte-exact.
"""
import hashlib, io, json, os, random, shutil, subprocess, sys, tempfile
from pathlib import Path

rar7, rar6 = sys.argv[1], sys.argv[2]
out = Path(sys.argv[3] if len(sys.argv) > 3 else "testdata/archives").resolve()
PASSWORD = "päss wörd д"  # not ASCII on purpose
out.mkdir(parents=True, exist_ok=True)
for old in out.iterdir():
    old.unlink() if old.is_file() else shutil.rmtree(old)

work = Path(tempfile.mkdtemp())
tree = work / "tree"
rnd = random.Random(20261130)
files = {
    "readme.txt": b"Plain text.\nSecond line.\n",
    "empty.bin": b"",
    "docs/note.txt": "Купити хліб\n".encode(),
    "docs/фото відпустки.txt": b"unicode name\n",
    "docs/deep/er/still/file with spaces.dat": bytes(rnd.getrandbits(8) for _ in range(5000)),
    "data/random.bin": bytes(rnd.getrandbits(8) for _ in range(70000)),
    "data/zeros.bin": bytes(65536),
    "data/text.csv": ("id,name\n" + "".join(f"{i},item{i}\n" for i in range(2000))).encode(),
}
empty_dirs = ["docs/empty folder"]
for rel, data in files.items():
    p = tree / rel; p.parent.mkdir(parents=True, exist_ok=True); p.write_bytes(data)
    os.utime(p, (1_700_000_000, 1_700_000_000))
for rel in empty_dirs:
    (tree / rel).mkdir(parents=True, exist_ok=True)
for p in [tree, *tree.rglob("*")]:
    os.utime(p, (1_700_000_000, 1_700_000_000))

(out / "expected.json").write_text(json.dumps({
    "password": PASSWORD,
    "files": {rel: {"size": len(d), "sha256": hashlib.sha256(d).hexdigest()} for rel, d in sorted(files.items())},
    "dirs": sorted({str(Path(rel).parent) for rel in files if "/" in rel} | set(empty_dirs) | {"docs/deep", "docs/deep/er", "docs/deep/er/still"}),
}, indent=1, ensure_ascii=False) + "\n")

def run(*cmd, cwd=tree):
    subprocess.run(cmd, cwd=cwd, check=True, stdout=subprocess.DEVNULL, env={**os.environ, "LC_ALL": "C.UTF-8"})

listing = sorted(os.listdir(tree))
# zip: deflate, plain; with ZipCrypto; with AES-256 (pyzipper)
run("zip", "-q", "-r", "-X", str(out / "plain.zip"), *listing)
run("zip", "-q", "-r", "-X", "-P", "secret-zipcrypto", str(out / "zipcrypto.zip"), *listing)
import pyzipper
with pyzipper.AESZipFile(out / "aes.zip", "w", compression=pyzipper.ZIP_DEFLATED, encryption=pyzipper.WZ_AES) as z:
    z.setpassword(PASSWORD.encode())
    for rel in sorted(files): z.write(tree / rel, rel)
    for rel in empty_dirs: z.write(tree / rel, rel + "/")
# 7z: plain, and encrypted with encrypted header
import py7zr
with py7zr.SevenZipFile(out / "plain.7z", "w") as z: z.writeall(tree, ".")
with py7zr.SevenZipFile(out / "encrypted.7z", "w", password=PASSWORD, header_encryption=True) as z: z.writeall(tree, ".")
# tar family
run("tar", "--sort=name", "--owner=0", "--group=0", "--numeric-owner", "-cf", str(out / "plain.tar"), *listing)
for ext, comp in (("tar.gz", "gzip -n"), ("tar.xz", "xz"), ("tar.bz2", "bzip2")):
    data = (out / "plain.tar").read_bytes()
    p = subprocess.run(comp.split() + ["-c", "-9"], input=data, check=True, capture_output=True)
    (out / f"plain.{ext}").write_bytes(p.stdout)
# single compressed file
single = files["docs/note.txt"]
(out / "note.txt.gz").write_bytes(subprocess.run(["gzip", "-n", "-c"], input=single, check=True, capture_output=True).stdout)
(out / "note.txt.xz").write_bytes(subprocess.run(["xz", "-c"], input=single, check=True, capture_output=True).stdout)
(out / "note.txt.bz2").write_bytes(subprocess.run(["bzip2", "-c"], input=single, check=True, capture_output=True).stdout)
# RAR 4 and 5: compressed and stored
for ver, name, rar in ((4, "rar4", rar6), (5, "rar5", rar7)):
    run(rar, "a", "-r", "-ep1", f"-ma{ver}", "-m3", "-idq", str(out / f"{name}.rar"), *listing)
    run(rar, "a", "-r", "-ep1", f"-ma{ver}", "-m0", "-idq", str(out / f"{name}-stored.rar"), *listing)
shutil.rmtree(work)
for p in sorted(out.iterdir()): print(f"{p.stat().st_size:8d} {p.name}")

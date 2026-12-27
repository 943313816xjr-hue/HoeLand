"""Package the portable UI kit and reject stale source copies."""
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

root = Path(__file__).resolve().parents[1]
kit = root / "ui-kit"
java = Path("src/main/java/dev/hoeland")
shared = root / "fabric" / java
target = kit / "ui" / java
source = {p.relative_to(shared) for p in (shared / "client").glob("*.java")}
source.add(Path("NameRules.java"))
if source != {p.relative_to(target) for p in target.rglob("*.java")}:
    raise SystemExit("Client source list differs between fabric and ui-kit")
pairs = [(shared / p, target / p) for p in source]
for platform, folder, files in [
    ("paper", "server", ["Menu.java", "RenameWire.java"]),
    ("fabric", "fabric", ["Menu.java", "Rename.java"]),
]:
    for file in files:
        pairs.append((root / folder / java / file, kit / "reference" / platform / file))
for left, right in pairs:
    if left.read_bytes() != right.read_bytes():
        raise SystemExit(f"Out-of-date reference: {right.relative_to(root)}")

out = root / "dist/HoeLand-UI-Kit-Beta6.zip"
out.parent.mkdir(exist_ok=True)
files = [kit / "ui/build.py", *kit.glob("*.md")]
for folder in [kit / "ui/src", kit / "reference"]:
    files.extend(p for p in folder.rglob("*") if p.suffix in {".java", ".json", ".png"})
with ZipFile(out, "w", compression=ZIP_DEFLATED) as archive:
    for file in sorted(files):
        if file.is_symlink() or kit not in file.resolve().parents:
            raise ValueError(file)
        archive.write(file, "HoeLand-UI-Kit/" + file.relative_to(kit).as_posix())
with ZipFile(out) as archive:
    if archive.testzip():
        raise RuntimeError("Invalid archive")
print(out)

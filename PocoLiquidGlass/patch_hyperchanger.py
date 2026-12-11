#!/usr/bin/env python3
"""Create a POCO-only HyperChanger build from the pinned upstream source."""
from pathlib import Path
import re
import sys

root = Path(sys.argv[1]).resolve()
if not (root / "app/src/main/resources/META-INF/xposed/scope.list").is_file():
    raise SystemExit("HyperChanger source tree not found")

extensions = {
    ".java", ".kt", ".kts", ".cpp", ".h", ".xml", ".list", ".prop",
    ".md", ".txt", ".gradle", ".properties", ".cmake", ".json"
}
changed = []
for path in root.rglob("*"):
    if not path.is_file() or path.suffix.lower() not in extensions:
        continue
    try:
        original = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        continue
    updated = original.replace("com.miui.home", "com.mi.android.globallauncher")
    if updated != original:
        path.write_text(updated, encoding="utf-8")
        changed.append(path.relative_to(root).as_posix())

gradle = root / "app/build.gradle.kts"
text = gradle.read_text(encoding="utf-8")
text = re.sub(r'versionCode\\s*=\\s*\\d+', "versionCode = 1020340", text)
text = re.sub(r'versionName\\s*=\\s*"[^"]+"', 'versionName = "1.2.3-poco1"', text)
gradle.write_text(text, encoding="utf-8")

for path in (root / "app/src/main/res").glob("values*/strings.xml"):
    text = path.read_text(encoding="utf-8")
    text = re.sub(
        r'(<string\\s+name="app_name"[^>]*>).*?(</string>)',
        r'\\1POCO Liquid Glass\\2',
        text,
        flags=re.DOTALL,
    )
    path.write_text(text, encoding="utf-8")

scope = root / "app/src/main/resources/META-INF/xposed/scope.list"
scope_text = scope.read_text(encoding="utf-8")
if "com.mi.android.globallauncher" not in scope_text.splitlines():
    raise SystemExit("POCO launcher was not added to the static Xposed scope")

for rel in (
    "app/src/main/cpp/dock_entry.cpp",
    "app/src/main/cpp/folder_entry.cpp",
    "app/src/main/cpp/module_safety.h",
):
    body = (root / rel).read_text(encoding="utf-8")
    if "com.mi.android.globallauncher" not in body:
        raise SystemExit(f"POCO package replacement missing in {rel}")

print("POCO package conversion applied to", len(changed), "source/documentation files")
print("Changed files:")
for name in changed:
    print(" -", name)
print("Static Xposed scope:", scope.read_text(encoding="utf-8").strip().splitlines())

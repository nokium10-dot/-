#!/usr/bin/env python3
"""Add the POCO Launcher package to an LSPosed module's static scope list.

This only edits META-INF/xposed/scope.list. It does NOT patch hook code,
rebuild resources, align or sign the APK. Treat the output as an unsigned
intermediate ZIP/APK and do not install it until it has been properly signed
and tested on-device.
"""
from __future__ import annotations
import argparse
import hashlib
import zipfile
from pathlib import Path

TARGET = "com.mi.android.globallauncher"
SCOPE_PATH = "META-INF/xposed/scope.list"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input_apk", type=Path)
    parser.add_argument("output_apk", type=Path)
    args = parser.parse_args()

    if not args.input_apk.is_file():
        parser.error(f"APK not found: {args.input_apk}")
    if args.input_apk.resolve() == args.output_apk.resolve():
        parser.error("Input and output must be different files")

    with zipfile.ZipFile(args.input_apk, "r") as src:
        if SCOPE_PATH not in src.namelist():
            parser.error(f"Not an LSPosed static-scope APK: missing {SCOPE_PATH}")
        scope = src.read(SCOPE_PATH).decode("utf-8").splitlines()
        if TARGET not in scope:
            scope.append(TARGET)
        updated = ("\n".join(scope).rstrip() + "\n").encode("utf-8")

        args.output_apk.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(args.output_apk, "w") as dst:
            for info in src.infolist():
                data = updated if info.filename == SCOPE_PATH else src.read(info.filename)
                dst.writestr(info, data)

    digest = hashlib.sha256(args.output_apk.read_bytes()).hexdigest()
    print(f"Created intermediate APK: {args.output_apk}")
    print(f"Added scope: {TARGET}")
    print(f"SHA-256: {digest}")
    print("WARNING: output is not signed; hook compatibility is not verified.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

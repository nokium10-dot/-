# Build notes

The build workflow checks out the pinned HyperChanger upstream revision, converts launcher-specific package references to POCO Launcher, then builds the API 102 module with the upstream Android 17 / NDK toolchain.

A successful CI build confirms APK compilation only. Runtime compatibility with the POCO X8 Pro launcher binary must still be verified on-device.
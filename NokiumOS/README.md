# Nokium OS

Experimental macOS-inspired desktop environment packaged as a Windows desktop application.

Preview features: translucent desktop, animated windows, menu bar, floating Dock, app launcher, quick control panel, Finder-style file browser mockup, theme and wallpaper settings, notes, browser shell, gallery and system monitor mockups.

Build requirements: Node.js 22 and Rust stable.

Commands:
- npm install
- npm run tauri -- dev
- npm run tauri -- build

The GitHub Actions workflow builds Windows NSIS EXE and MSI installers.

Scope note: this preview is a desktop shell, not a standalone operating system or hardware virtual machine yet. The file manager, browser and system monitor are interface prototypes. Native Windows file access, persistent app data, a real browser engine, VM integration and compatibility layers are future milestones.
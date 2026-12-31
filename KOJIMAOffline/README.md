# KOJIMA HOME OFFLINE

Standalone Android app for discovering devices on the current Wi-Fi LAN without cloud accounts or remote services.

## Current implementation
- Detects the active Wi-Fi IPv4 subnet from Android ConnectivityManager.
- Probes common local service ports and reports responding hosts with IP and open ports.
- Categorizes likely cameras, media devices, IoT endpoints and generic network devices.
- All scan targets are derived from the connected private Wi-Fi subnet; no external hostnames or cloud APIs are contacted.

## Important limits
This first version is a local network discovery tool, not a universal smart-home controller. Some devices do not expose any probed TCP port and therefore may not appear. Android may hide MAC addresses and vendor details from ordinary apps. Device type labels are heuristic. Tuya devices may require local keys and a supported local protocol for control.

## Build
Open this folder as an Android Gradle project, or run the Build KOJIMA HOME OFFLINE GitHub Actions workflow from the repository Actions tab.

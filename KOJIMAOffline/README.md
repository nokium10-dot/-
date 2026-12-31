# KOJIMA HOME OFFLINE

Standalone Android app for discovering KOJIMA Wi-Fi smart-home devices on the phone's physical local Wi-Fi network. Scans are pinned to Wi-Fi even when Android has an active VPN route.

## KOJIMA Wi-Fi product families

The recognition catalogue includes Wi-Fi models published by KOJIMA:
- Smart plugs and power strips: KOJIMA-SS-Wi-Fi-EU, KOJIMA-SS-Wi-Fi-EU-LITE, KOJIMA-PS-WI-FI-EU.
- Wi-Fi relays / switch modules: KOJIMA-SR-WI-FI-EU, KOJIMA-SR-II-WI-FI-EU, KOJIMA-SR-WI-FI-RF-EU.
- Wi-Fi lamps and luminaires: E27, E14, GU10, RGB/RGBIC strips, ceiling lights and night lights.
- Wi-Fi cameras and sensors where their local network service is visible.

The app does not add Zigbee, Bluetooth or 433 MHz radio scanning. Zigbee wall switches and radio-only switches are not Wi-Fi hosts and cannot be detected or controlled directly by the phone's Wi-Fi adapter.

## Local discovery methods (1.3.0)

- Physical Wi-Fi route selection. TCP and UDP sockets are explicitly bound to the Wi-Fi network so an active VPN does not redirect LAN probes into the VPN tunnel.
- Full IPv4 subnet sweep across the detected Wi-Fi subnet.
- Expanded TCP port checks for web panels, RTSP cameras, MQTT, Tuya LAN and common smart-home/network services.
- ARP cache import so hosts already learned by Android can appear even when their TCP ports are closed.
- SSDP / UPnP queries for general devices, gateways and media renderers; records include advertised device description URL and port.
- Android NSD / mDNS / DNS-SD discovery for HTTP, HomeKit, Shelly, Tuya, Smart Life, MiIO, MiOT, Yeelight, Google Cast, AirPlay and Matter services.
- ONVIF WS-Discovery for compatible network cameras.
- Tuya LAN UDP listeners on 6666 and 6667, including legacy JSON/AES payload parsing.
- Active Tuya 3.5 discovery on UDP 7000 using the LAN discovery request; replies are received on the same bound socket and parsed as 6699/AES-GCM frames.
- Yeelight-compatible LAN bulb discovery on UDP 1982.

## Compatibility limits

No single protocol can enumerate every device on every router. Results depend on device firmware, whether LAN discovery is enabled, Wi-Fi client isolation, VLAN separation and whether the device responds locally. Devices that communicate only through a vendor cloud, a different isolated subnet, Zigbee, BLE or 433 MHz cannot be discovered as ordinary Wi-Fi hosts with this app.

Tuya announcements can expose a device ID, product key and protocol version, but do not necessarily expose the KOJIMA retail model name. When firmware hides the model, the app may list it as a Tuya Wi-Fi device. Local control requires a verified device protocol, the device's individual local key and a model-specific datapoint map. The app does not guess local keys or pretend that a packet was a successful switch command.

Camera discovery does not automatically unlock video. Viewing still requires a camera-provided local RTSP/ONVIF stream and, when enabled, its credentials.

## Build

Open this folder as an Android Gradle project, or run the Build KOJIMA HOME OFFLINE GitHub Actions workflow from the repository Actions tab.
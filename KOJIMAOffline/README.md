# KOJIMA HOME OFFLINE

Standalone Android app for discovering KOJIMA smart-home devices on the current local network. Discovery is designed to work without cloud access or an internet connection.

## Device families in the recognition catalogue

The built-in model catalogue includes identifiers published for KOJIMA HOME-compatible products:
- Wi-Fi smart plugs and power strips: KOJIMA-SS-Wi-Fi-EU, KOJIMA-SS-Wi-Fi-EU-LITE, KOJIMA-PS-WI-FI-EU.
- Wi-Fi and Zigbee relays/switches: KOJIMA-SR-* and KOJIMA-SS-ZGB-*.
- E27, E14, GU10 and Zigbee GU5.3/GX53 lamps.
- RGB/RGBIC strips, ceiling lights and night lights.
- Temperature/humidity, motion and vibration sensors.
- Wi-Fi cameras, including SSC camera model identifiers.

## Local discovery protocols

- IPv4 subnet scan of common TCP service ports.
- SSDP / UPnP multicast discovery.
- Android NSD (mDNS / DNS-SD) discovery for common smart-home service types.
- ONVIF WS-Discovery for compatible network cameras.
- Passive Tuya-LAN UDP announcement detection on ports 6666 and 6667, including known KOJIMA model-string matching when the firmware exposes readable identifiers.

All scan destinations are limited to the currently connected private Wi-Fi network or its standard local multicast groups. No external servers, cloud endpoints or vendor accounts are contacted.

## Important compatibility limits

The model catalogue is a recognition list, not proof that every listed model exposes a local control API. The public KOJIMA catalogue includes Wi-Fi, Zigbee, Bluetooth and 433 MHz variants:
- Wi-Fi devices can be discovered only when they expose a reachable service or local protocol announcement.
- Tuya-LAN discovery is passive and best-effort. Some firmware sends encrypted announcements or requires a vendor-app handshake; encrypted payloads are not decrypted.
- Zigbee devices are not directly visible as Wi-Fi hosts. They require a compatible Zigbee coordinator/gateway on the LAN and a supported gateway API.
- Bluetooth devices require a separate BLE scan and Android nearby-device permissions.
- 433 MHz devices require compatible radio hardware; a phone's Wi-Fi adapter cannot receive those signals.
- ONVIF discovers compatible cameras but does not automatically provide their video stream or credentials.
- Local control is not enabled merely because a device is discovered. Each model/firmware needs a verified command protocol, and some platforms require per-device local keys. This build does not guess keys or send control commands.

## Build

Open this folder as an Android Gradle project, or run the **Build KOJIMA HOME OFFLINE** GitHub Actions workflow from the repository Actions tab.


## Wi-Fi discovery improvements (1.1.0)

- SSDP/UPnP request uses correctly terminated CRLF lines.
- Expanded DNS-SD/mDNS service browse: HTTP, HomeKit, Matter, Tuya, MiOT, Yeelight, Google Cast and AirPlay.
- Yeelight-compatible bulb discovery on UDP 1982.
- For devices that answer the Yeelight probe, local TCP commands for power on/off and brightness are exposed in the device card.
- Tuya LAN UDP 6666/6667 announcements are inspected; supported 55AA discovery payloads are decoded to extract device ID, product key and protocol version.
- Tuya control is not claimed: protocol 3.3+ requires the individual device local key and a model-specific datapoint map. The app does not guess keys.
- Wi-Fi subnet TCP checks include common web, RTSP, MQTT and Tuya ports.

This build intentionally targets Wi-Fi devices only. Zigbee, Bluetooth and 433 MHz radio devices are excluded.

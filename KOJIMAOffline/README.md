# KOJIMA HOME OFFLINE

Android app for discovering and interacting with devices on the phone's active home Wi-Fi network. The app uses ordinary Android system routing and does not force-bind sockets to a manually selected network.

## Scan coverage (1.5.0)

- Scans the current IPv4 Wi-Fi subnet (up to /16) and uses ARP neighbor resolution to identify hosts even when their TCP ports are closed.
- TCP service probes include common web, camera/RTSP, Tuya, MQTT, NAS, printer, media and smart-home service ports.
- SSDP / UPnP discovery for routers, gateways, media players and smart-home bridges.
- ONVIF WS-Discovery for supported IP cameras.
- Android NSD / mDNS discovery for HomeKit, Shelly, Tuya, Smart Life, MiIO, MiOT, Yeelight, WLED, ESPHome, Arduino, Matter, Google Cast, AirPlay, printers, MQTT and Home Assistant.
- Tuya LAN UDP discovery on 6666/6667 and active v3.5 discovery on UDP 7000.
- Yeelight LAN discovery on UDP 1982.
- Additional read-only protocol probes: CoAP, BACnet/IP, KNXnet/IP, ECHONET Lite and Xiaomi MiIO.

## Actions on every device card

- Copy the local IP address.
- Open the device IP in the browser (and use an advertised web port when one was discovered).
- Show details: type, IP, ports and discovery source.
- Test the device's TCP services again and display diagnostic results.
- For recognized cameras, open the RTSP viewer and enter a stream URL.
- For Yeelight-compatible bulbs, show power and brightness controls.

## KOJIMA Wi-Fi models

The recognition catalogue includes KOJIMA Wi-Fi smart plugs and power strips, Wi-Fi relays/switch modules, E27/E14/GU10 lamps, RGB/RGBIC lighting, luminaires, sensors and Wi-Fi cameras. Exact retail model names appear only when the device firmware or discovery packet exposes them.

## Limits

The phone must already be connected to the same Wi-Fi network as the devices. Discovery may be restricted by Wi-Fi client isolation, VLANs, disabled LAN discovery or router multicast/broadcast filtering. Zigbee, Bluetooth-only and 433 MHz-only devices are not directly discoverable through Wi-Fi; this app intentionally does not scan Zigbee, Bluetooth or 433 MHz.

Discovery is not the same as control. Generic cards have useful diagnostic actions, but actual switching/video playback requires a protocol the device supports. Tuya/KOJIMA local control requires the per-device local key and a verified datapoint map; the app does not guess these values. Camera video requires a valid RTSP/ONVIF stream URL and credentials when enabled.

## Build

Open this folder as an Android Gradle project, or run the Build KOJIMA HOME OFFLINE GitHub Actions workflow from the repository Actions tab.

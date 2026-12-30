# NetProbe USB

Non-rooted Android network testing app for USB Ethernet (USB-C / OTG) NICs.

## Features
- **CDP & LLDP Switch Discovery (Non-Root via Android USB Host API)**
  - Supports **USB CDC-ECM** (including multi-config Realtek RTL8153 / ASIX AX88179A adapters), **Realtek RTL8152 / RTL8153 / RTL8156**, **ASIX AX88179 / AX88178A**, **ASIX AX88772 / AX88178**, plus a generic raw bulk-IN signature scanner fallback.
  - Decodes **LLDP** (IEEE 802.1AB, 802.1 PVID/VLAN names, 802.3 speed/duplex/PoE, LLDP-MED Voice VLAN & PoE) and **CDP v1/v2** (Device ID, Port ID, Platform, Native VLAN, Voice VLAN, Duplex, PoE, VTP Domain, Management IPs, Software Version).
  - Unwraps 802.1Q / 802.1ad VLAN-tagged frames.
- **Gateway & IP Inspection**
  - Monitors Android's Ethernet link (`TRANSPORT_ETHERNET`) via `ConnectivityManager` even on isolated switches without Internet.
  - Displays interface (`eth0`), IPv4/CIDR, subnet mask, **Default Gateway**, DNS servers, IPv6, and MTU.
  - One-tap **Ping Gateway** strictly over the USB Ethernet interface.
- **Internet Connectivity & Ping Test**
  - Binds DNS resolution and ICMP ping strictly to the USB Ethernet `Network` so Wi-Fi or Cellular cannot mask a broken drop.
  - Automatic TCP port 443/53/80 fallback check if corporate firewalls block ICMP ping.
- **One-Tap Field Report**
  - Copy or share a plain-text network drop test summary straight to tickets or chat.

## How Non-Root CDP / LLDP Works on Stock Android
Stock Android blocks raw L2 sockets (`AF_PACKET`) on `eth0`. To read CDP/LLDP without root, NetProbe USB claims the USB Ethernet adapter directly via Android's `UsbManager` API and configures promiscuous/all-multicast RX in userspace.

Because claiming a USB device temporarily detaches Android's kernel `eth0` driver, tapping **Run Full Test** automatically runs tests in the optimal order:
1. Reads **IP / Default Gateway / DNS** and pings the **Gateway** and **Internet** while Android owns `eth0`.
2. Requests USB Host permission and listens for **CDP** (every ~60s) and **LLDP** (every ~30s) directly from the USB NIC.
3. When finished sniffing, stop capture (and unplug/replug the adapter if your phone does not auto-rebind `eth0`).

## Building
```bash
gradle testDebugUnitTest assembleDebug
```
The compiled debug APK is output to:
`app/build/outputs/apk/debug/app-debug.apk`

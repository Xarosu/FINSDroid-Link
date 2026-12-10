# FINSDroid Link

Android demo app that talks to **OMRON PLCs** (CP1, CP2E, CJ, CS series) over **Ethernet or Wi-Fi** using the **FINS** protocol — written from scratch in Kotlin, with no external communication libraries.

[Versión en español](README.es.md)

> OMRON is a trademark of OMRON Corporation. This project is not affiliated with or endorsed by OMRON.

## Features

- **FINS/TCP** (with node address handshake) and **FINS/UDP**
- **Read / write** words and bits in CIO, W, H, A and D areas (`D100`, `W10.05`, `CIO0.01`…)
- Values in decimal, signed decimal, hexadecimal or binary
- **Monitor table**: a list of addresses refreshed every *n* ms; tap a bit to toggle it, tap a word to write it
- **Frame log**: every FINS frame sent and received, in hex — useful to learn the protocol or debug a PLC
- **PLC info**: model and version (05 01), RUN/MONITOR/PROGRAM mode (06 01) and clock (07 01)
- **Built-in simulator**: an in-memory PLC that answers with real FINS frames, so you can try the app without hardware
- **Network selection**: force the USB-Ethernet adapter even when Wi-Fi is on (Android otherwise routes through the default network)
- English and Spanish

## Requirements

- Android 7.0 (API 24) or newer
- A PLC with Ethernet and FINS enabled, reachable from the phone or tablet (see [Connecting to the PLC](#connecting-to-the-plc))

## Connecting to the PLC

The device needs an IPv4 address in the PLC subnet (e.g. PLC `192.168.250.1`, device `192.168.250.10`). How to get it depends on the device:

| Option | Works with | Notes |
|--------|-----------|-------|
| **Wi-Fi** in the PLC network | Any device | Easiest. The PLC must be on a network with a Wi-Fi access point (or a small router connected to the PLC). Set a static IP on the Wi-Fi network if there is no DHCP. |
| **USB-Ethernet adapter, static IP** | Devices whose Ethernet settings allow a static IP: Samsung phones and tablets, many tablets | Direct cable to the PLC. On Samsung: turn the Ethernet switch **off**, open *Configure Ethernet device*, set the static IP and save, then turn Ethernet back on. |
| **USB-Ethernet adapter + router with DHCP** | Any device, including phones without static IP (Pixel, Xiaomi…) | Put a small router or travel router between the device and the PLC, with DHCP serving addresses in the PLC subnet. |
| USB-Ethernet adapter, direct, no DHCP | ❌ Most phones | Stock Android only supports DHCP on Ethernet. A PLC does not run a DHCP server, so the adapter never gets an IP address. |

In the app, **Auto** uses the Ethernet adapter only when it has an IPv4 address and otherwise falls back to the default network (usually Wi-Fi). Choosing **Ethernet** forces the cable even when Wi-Fi is on, and reports an error if the adapter has no IP address.

An app cannot set the Ethernet IP address itself: Android reserves that to system apps and device-management tools.

## Using it

1. **Connection** tab: choose *Simulator*, *FINS/TCP* or *FINS/UDP*, enter the PLC IP (default port 9600) and tap **Connect**.
2. **Read/Write** tab: type an address and the number of words, tap **Read**. To write, type an address and a value.
3. **Monitor** tab: add addresses and switch on **Auto refresh**.
4. **Frames** tab: see the raw traffic.

Addresses: `D100`, `DM100`, `W10`, `H5`, `A448`, `CIO0` or just `0`. Bits: `W10.05`, `CIO0.01`, `D100.15`.
Values: `123`, `-5`, `0x1F`, `#1F`, `0b1010`; several words at once: `1,2,3`; bits: `1`/`0`, `on`/`off`.

### FINS nodes

- **FINS/TCP**: leave the local node empty. The phone asks the PLC to assign one and the PLC replies with its own node.
- **FINS/UDP**: by default the PLC node is the last number of the PLC IP and the local node is the last number of the phone IP. The PLC must be able to answer the phone's IP — check the FINS address conversion settings of the PLC's Ethernet port (e.g. automatic generation) in CX-Programmer / Sysmac Studio.

## How FINS works (short version)

Every command is a FINS frame:

```
ICF RSV GCT DNA DA1 DA2 SNA SA1 SA2 SID | MRC SRC | parameters
80  00  02  00  01  00  00  0A  00  00  | 01  01  | 82 0064 00 0001
                ^PLC node   ^our node  ^SID  ^read   ^DM ^100   ^1 word
```

The response repeats the header (ICF `C0`, source and destination swapped), the command code, a 2-byte **end code** (`0000` = OK) and the data.

- **FINS/UDP** sends the frame as is in a UDP datagram to port 9600.
- **FINS/TCP** wraps each message in a 16-byte header: `"FINS"`, length (from the command field on), command, error code. After connecting, the client sends its node (`FINS` `0000000C` `00000000` `00000000` `00000000` = "assign me a node") and the PLC answers with the client and server nodes. Then frames go with command `00000002`.

The protocol code lives in [`app/src/main/java/io/github/xarosu/finsdroid/fins`](app/src/main/java/io/github/xarosu/finsdroid/fins) and has no Android dependencies:

| File | Purpose |
|------|---------|
| `FinsArea.kt` | Memory areas and their word/bit codes |
| `FinsAddress.kt` | Parsing and formatting of `D100`, `W10.05`… |
| `FinsFrame.kt` | Building commands and validating responses |
| `FinsTransport.kt` | FINS/TCP and FINS/UDP transports |
| `FinsClient.kt` | High level API: read/write words and bits, PLC info |
| `FinsErrors.kt` | End codes and FINS/TCP error codes |
| `FinsSimulatorTransport.kt` | In-memory PLC |

## Building

Open the project in Android Studio (JDK 17) or:

```bash
./gradlew assembleDebug   # APK in app/build/outputs/apk/debug/
./gradlew test            # unit tests (protocol, simulator, FINS/TCP over localhost)
```

## Status

Version 0.1.0. The protocol layer is covered by unit tests, including a fake FINS/TCP server on localhost. It has not yet been tested against every PLC family — reports and pull requests are welcome.

## Licence

Copyright (C) 2026 X. Rodriguez

This program is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License** as published by the Free Software Foundation, either **version 3** of the License, or (at your option) any later version. See [LICENSE](LICENSE).

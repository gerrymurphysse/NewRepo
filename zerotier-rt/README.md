# ZeroTier Niagara N4 Driver (`zerotier-rt`)

A Niagara N4 module that enables connectivity over ZeroTier virtual networks
**without installing the ZeroTier client**.  The full ZeroTier protocol stack
is embedded as a JNI native library via
[libzt](https://github.com/zerotier/libzt).

---

## Feasibility Summary

**Yes — it is possible**, with the following conditions:

| Requirement | Status | How |
|---|---|---|
| No ZeroTier daemon / client install | ✅ | libzt embeds the full ZT stack via JNI |
| No other software installations | ✅ | Self-contained JAR + bundled native `.so`/`.dll` |
| Network discovery disabled | ✅ | Network ID is configured, not discovered |
| Node discovery after joining | ✅ | Peer-list API + ZT-socket IP scan |
| Java / Niagara N4 compatible | ✅ | libzt ships Java bindings (`com.zerotier.sockets`) |
| Runs on Linux (JACE/supervisor) | ✅ | Linux x86-64 and ARM64 native builds available |
| Runs on Windows (Workbench) | ✅ | Windows x64 native build available |

---

## Architecture

```
Niagara Station
└─ BZeroTierNetwork           ← top-level component (one per ZT network)
   ├─ Properties: networkId, storagePath, servicePort, ...
   ├─ Status:     ztStatus, nodeId, assignedIPv4, assignedIPv6
   ├─ Actions:    start, stop, discoverNodes
   │
   └─ BZeroTierDevice (×N)   ← one per discovered ZeroTier peer
      ├─ Properties: ztNodeId, ipv4Address, connectivity, latencyMs, ...
      └─ Actions:    ping
```

```
BZeroTierNetwork
  │  uses
  ├─► ZeroTierNodeManager     ← wraps libzt ZeroTierNode lifecycle
  │     start / stop / waitForNetworkReady / event callbacks
  │
  └─► BZeroTierDiscovery      ← finds active nodes once network is ready
        Pass 1: ZeroTierNative.zts_get_peers()   (peer list)
        Pass 2: ZT socket TCP scan of /24 subnet (IP probing)

NativeLibLoader               ← extracts libzt .so/.dll from JAR on first use
```

---

## How It Works

### 1. Self-contained ZeroTier stack

libzt compiles the ZeroTier core into a shared library (`libzt.so` / `libzt.dll`)
and wraps it with Java JNI bindings.  The JAR produced by `./build.sh host-jar`
embeds the native binary, so no ZeroTier daemon or system package is needed.

`NativeLibLoader` extracts the platform-appropriate native from the classpath at
startup and calls `System.load()` with the absolute path — this works inside
Niagara's OSGi classloader where `System.loadLibrary()` can fail.

### 2. Network join (no discovery)

The ZeroTier network ID is a static configuration property (`networkId`).
No network enumeration is performed.  The node:

1. Reads/creates its identity from `storagePath` (stable node ID across restarts).
2. Connects to ZeroTier's global root servers (public Internet access required,
   or a self-hosted moon).
3. Joins the specified network.
4. Receives an IP assignment from the network controller.

### 3. Node discovery

Once the network transport is ready, `BZeroTierDiscovery` runs two passes:

**Pass 1 — Peer list**
`ZeroTierNative.zts_get_peers()` returns the list of ZeroTier peers the node
knows about (from its peer cache or active routes).  This is instantaneous and
provides node IDs, latencies and path types (direct vs relayed).

**Pass 2 — IP subnet scan**
The assigned `/24` subnet is probed with short-timeout ZeroTier TCP socket
connections.  Hosts that respond are added as `BZeroTierDevice` children.
Probes are run concurrently (up to 32 at a time) for speed.

Discovered devices are added as child `BZeroTierDevice` slots under
`BZeroTierNetwork`.  Re-running discovery updates existing entries without
duplicating them.

---

## Setup

### 1. Build libzt

```sh
git clone https://github.com/zerotier/libzt
cd libzt
./build.sh host-jar          # requires JDK and CMake
cp libzt-*.jar /path/to/zerotier-rt/libs/libzt-java.jar
```

The resulting JAR contains both the Java classes and the native shared library
for the current platform.  For multi-platform deployments, build on each target
OS and merge the JARs.

### 2. Build the Niagara module

```sh
cd zerotier-rt
gradlew jar
```

This produces `build/zerotier-rt.jar`.  Copy it to your Niagara `modules/`
directory alongside `libzt-java.jar`.

### 3. Configure in Niagara Workbench

1. Open the station's component tree.
2. Add `BZeroTierNetwork` from the `zerotier` palette.
3. Set `networkId` to your 16-character hex ZeroTier network ID.
4. Optionally set `storagePath` (defaults to `~/.zerotier-niagara/<networkId>`).
5. Set `autoDiscover = true` to run discovery automatically on startup.
6. Save and enable the component.
7. Watch `ztStatus` — it will progress through:
   - `Starting...` → `Node online — joining network...` → `Ready`
8. Once `Ready`, invoke the `discoverNodes` action to find peers.

### 4. Connect to a discovered device

```java
BZeroTierNetwork ztNet = ...;  // slot lookup
BZeroTierDevice  peer  = (BZeroTierDevice) ztNet.get("zt_deadbeef01");

// Open a ZeroTier-encrypted TCP socket to port 502 (Modbus) on the peer
ZeroTierSocket sock = peer.openSocket(502);
InputStream  in  = sock.getInputStream();
OutputStream out = sock.getOutputStream();
// ... exchange data ...
sock.close();
```

---

## Key Classes

| Class | Purpose |
|---|---|
| `BZeroTierNetwork` | Niagara N4 component — network lifecycle + actions |
| `BZeroTierDevice` | Niagara N4 component — discovered peer node |
| `ZeroTierNodeManager` | Wraps libzt `ZeroTierNode` — start/stop/events |
| `BZeroTierDiscovery` | Peer list + IP scan — populates `BZeroTierDevice` children |
| `NativeLibLoader` | Extracts platform native from JAR, calls `System.load()` |

---

## Constraints & Notes

- **Public Internet access required** at startup to reach ZeroTier's root
  servers (or configure a self-hosted
  [moon](https://docs.zerotier.com/self-hosting/)).  After the initial
  handshake, traffic is peer-to-peer and no longer routes through ZeroTier
  infrastructure.
- **Network membership must be approved** in the ZeroTier Central dashboard
  (or your self-hosted controller) before the node receives an IP.
- **libzt is single-node** — one `ZeroTierNodeManager` per JVM process.
  If you need multiple ZT networks, join each from the same node.
- **Native library extraction** writes a small temp file on first startup.
  Ensure the JVM has write access to `java.io.tmpdir`.
- The `servicePort` property (default 9994) must be reachable outbound on UDP
  for direct peering; relayed paths work without it but with higher latency.

---

## File layout

```
zerotier-rt/
├── build.gradle              Gradle build (Niagara module + libzt dependency)
├── module.xml                Niagara module descriptor
├── README.md                 This file
└── src/main/java/com/zerotier/niagara/
    ├── BZeroTierNetwork.java     Top-level Niagara component
    ├── BZeroTierDevice.java      Discovered peer component
    ├── ZeroTierNodeManager.java  libzt node lifecycle manager
    ├── BZeroTierDiscovery.java   Node discovery (peer list + IP scan)
    └── NativeLibLoader.java      JNI native extraction / loading
```

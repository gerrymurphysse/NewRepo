package com.zerotier.niagara;

import com.zerotier.sockets.ZeroTierNative;
import com.zerotier.sockets.ZeroTierSocket;

import javax.baja.sys.BString;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * BZeroTierDiscovery
 *
 * Discovers active ZeroTier nodes on the joined virtual network.
 *
 * <h3>Strategy</h3>
 * Two complementary mechanisms are used, whichever is available:
 *
 * <ol>
 *   <li><b>Peer list</b> — ZeroTierNative exposes the list of known peers
 *       (nodes this ZT node has communicated with or has cached routes to).
 *       This is fast and gives us peer IDs, latencies and path types without
 *       any network probing.</li>
 *   <li><b>IP range scan</b> — Walks the /24 or /16 subnet of the assigned
 *       ZT IPv4 address and attempts a brief TCP connection on each host
 *       (concurrently, with a configurable timeout).  This finds nodes that
 *       are on the network but not yet in the peer cache.</li>
 * </ol>
 *
 * Discovered nodes are added as {@link BZeroTierDevice} children of the
 * parent {@link BZeroTierNetwork} component.  Existing children are updated
 * (not duplicated) if their ZT node ID is already present.
 *
 * <h3>Network discovery vs. node discovery</h3>
 * This class performs <em>node</em> discovery only — it assumes you already
 * know which ZeroTier network to join (configured via
 * {@link BZeroTierNetwork#networkId}).  It does <em>not</em> enumerate
 * ZeroTier networks.
 */
public class BZeroTierDiscovery {

    private static final Logger LOG = Logger.getLogger(BZeroTierDiscovery.class.getName());

    /** TCP port probed during IP scan (ZT management port is commonly open). */
    private static final int PROBE_PORT = 9993;

    /** Per-host connect timeout during IP scan (milliseconds). */
    private static final int CONNECT_TIMEOUT_MS = 800;

    /** Maximum concurrent probes during IP scan. */
    private static final int MAX_CONCURRENT_PROBES = 32;

    private final BZeroTierNetwork   network;
    private final ZeroTierNodeManager mgr;

    public BZeroTierDiscovery(BZeroTierNetwork network, ZeroTierNodeManager mgr) {
        this.network = network;
        this.mgr     = mgr;
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Runs discovery in a background thread.  Results are posted back to the
     * Niagara component tree via the Niagara API.
     */
    public void discover() {
        Thread t = new Thread(this::runDiscovery, "zt-discovery");
        t.setDaemon(true);
        t.start();
    }

    // =========================================================================
    // Discovery logic
    // =========================================================================

    private void runDiscovery() {
        LOG.info("[ZeroTier] Starting node discovery on network "
                 + Long.toHexString(mgr.getNetworkId()));

        Map<String, DiscoveredNode> found = new LinkedHashMap<>();

        // --- Pass 1: peer list from libzt -----------------------------------
        discoverViaPeerList(found);

        // --- Pass 2: subnet IP scan -----------------------------------------
        discoverViaIpScan(found);

        // --- Post results to Niagara component tree -------------------------
        postResults(found);

        LOG.info("[ZeroTier] Discovery complete — found " + found.size() + " node(s)");
    }

    // -------------------------------------------------------------------------
    // Pass 1: Peer list
    // -------------------------------------------------------------------------

    /**
     * Queries libzt for the list of known peers and records any that belong
     * to the joined network.
     *
     * libzt exposes peer information via ZeroTierNative static methods.
     * The peers() result is an array of long[] blocks where each block is:
     *   [0] = nodeId (long)
     *   [1] = latencyMs (int cast to long)
     *   [2] = role     (0=leaf, 1=upstream, 2=planet)
     *   [3] = pathCount
     *   [4] = isDirect (1=direct, 0=relay)
     *
     * NOTE: The exact peer-info layout may differ across libzt versions.
     *       Always check ZeroTierNative.zts_get_peer_count() first.
     */
    private void discoverViaPeerList(Map<String, DiscoveredNode> found) {
        try {
            int peerCount = ZeroTierNative.zts_get_peer_count();
            LOG.info("[ZeroTier] Known peer count: " + peerCount);

            if (peerCount <= 0) return;

            // zts_get_peers() returns a flat long[] encoding peer records.
            // Each record has ZeroTierNative.ZTS_PEER_INFO_STRUCT_SIZE entries.
            long[] peers = ZeroTierNative.zts_get_peers();
            if (peers == null || peers.length == 0) return;

            int stride = ZeroTierNative.ZTS_PEER_INFO_STRUCT_SIZE;
            for (int i = 0; i + stride <= peers.length; i += stride) {
                long  peerId    = peers[i];
                int   latency   = (int) peers[i + 1];
                // int role    = (int) peers[i + 2];  // unused here
                // int paths   = (int) peers[i + 3];
                boolean direct  = peers[i + 4] != 0;

                String hex = Long.toHexString(peerId);
                if (!found.containsKey(hex)) {
                    found.put(hex, new DiscoveredNode(hex, null, null, null, latency, direct));
                    LOG.fine("[ZeroTier] Peer found: " + hex
                             + " latency=" + latency + "ms direct=" + direct);
                }
            }
        } catch (UnsupportedOperationException e) {
            LOG.fine("[ZeroTier] Peer list not supported by this libzt build: " + e.getMessage());
        } catch (Exception e) {
            LOG.log(Level.WARNING, "[ZeroTier] Error reading peer list", e);
        }
    }

    // -------------------------------------------------------------------------
    // Pass 2: IP scan
    // -------------------------------------------------------------------------

    /**
     * Scans the ZeroTier subnet for responsive hosts using concurrent TCP
     * probes via ZeroTier sockets.
     *
     * Only the last octet is scanned (addresses .1 through .254) to keep
     * the probe count manageable for typical /24 ZT networks.
     */
    private void discoverViaIpScan(Map<String, DiscoveredNode> found) {
        InetAddress myIp = mgr.getIPv4Address();
        if (myIp == null) {
            LOG.fine("[ZeroTier] No IPv4 assigned — skipping IP scan");
            return;
        }

        byte[] addr = myIp.getAddress();
        if (addr.length != 4) {
            LOG.fine("[ZeroTier] Non-IPv4 address — skipping IP scan");
            return;
        }

        // Build list of candidate IPs (same /24, .1 through .254, skip self)
        List<String> candidates = new ArrayList<>(254);
        for (int i = 1; i <= 254; i++) {
            byte[] candidate = Arrays.copyOf(addr, 4);
            candidate[3] = (byte) i;
            if (Arrays.equals(candidate, addr)) continue; // skip self
            candidates.add(
                (candidate[0] & 0xFF) + "." +
                (candidate[1] & 0xFF) + "." +
                (candidate[2] & 0xFF) + "." +
                (candidate[3] & 0xFF));
        }

        LOG.info("[ZeroTier] Scanning " + candidates.size()
                 + " addresses in " + subnet(addr) + "/24");

        ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_PROBES,
                r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });

        AtomicInteger probeCount = new AtomicInteger(0);
        List<Future<DiscoveredNode>> futures = new ArrayList<>();

        for (String ip : candidates) {
            futures.add(pool.submit(() -> probeHost(ip, probeCount)));
        }

        for (int i = 0; i < futures.size(); i++) {
            try {
                DiscoveredNode node = futures.get(i).get(CONNECT_TIMEOUT_MS * 2L, TimeUnit.MILLISECONDS);
                if (node != null && !found.containsKey(node.nodeIdHex)) {
                    found.put(node.nodeIdHex, node);
                }
            } catch (TimeoutException | InterruptedException | ExecutionException ignored) {
                // Host not reachable or not a ZT node
            }
        }

        pool.shutdownNow();
        LOG.info("[ZeroTier] IP scan complete — probed " + probeCount.get() + " hosts");
    }

    /**
     * Attempts to connect to the ZeroTier management port on {@code ip}.
     * Returns a {@link DiscoveredNode} if the host responds, null otherwise.
     */
    private DiscoveredNode probeHost(String ip, AtomicInteger probeCount) {
        probeCount.incrementAndGet();
        try (ZeroTierSocket sock = new ZeroTierSocket(ip, PROBE_PORT)) {
            sock.setSoTimeout(CONNECT_TIMEOUT_MS);
            long rtt = 0L; // RTT not easily measurable here
            LOG.fine("[ZeroTier] Probe hit: " + ip);
            // We don't have the ZT node ID from a TCP probe alone.
            // Use the IP as a placeholder key; the peer-list pass enriches it.
            return new DiscoveredNode("ip:" + ip,
                    parseInet(ip), null, null, (int) rtt, false);
        } catch (Exception e) {
            return null; // Host not reachable
        }
    }

    // -------------------------------------------------------------------------
    // Post results to Niagara
    // -------------------------------------------------------------------------

    private void postResults(Map<String, DiscoveredNode> found) {
        if (found.isEmpty()) {
            LOG.info("[ZeroTier] No nodes discovered");
            return;
        }

        // Build a set of already-existing child device node IDs
        Set<String> existing = new HashSet<>();
        BZeroTierDevice[] current = getExistingDevices();
        for (BZeroTierDevice d : current) {
            existing.add(d.getZtNodeId());
        }

        for (DiscoveredNode n : found.values()) {
            if (existing.contains(n.nodeIdHex)) {
                // Update existing device
                BZeroTierDevice dev = findDeviceById(current, n.nodeIdHex);
                if (dev != null) {
                    dev.set(BZeroTierDevice.connectivity,
                            BString.make(n.direct ? "Direct" : "Relayed"));
                    dev.set(BZeroTierDevice.latencyMs, BString.make(String.valueOf(n.latencyMs)));
                    if (n.ipv4 != null) {
                        dev.set(BZeroTierDevice.ipv4Address,
                                BString.make(n.ipv4.getHostAddress()));
                    }
                }
                LOG.fine("[ZeroTier] Updated existing device: " + n.nodeIdHex);
            } else {
                // Add new device
                BZeroTierDevice dev = BZeroTierDevice.create(
                        n.nodeIdHex, n.ipv4, n.ipv6, n.mac, n.latencyMs, n.direct);
                String slotName = "zt_" + n.nodeIdHex.replaceAll("[^a-zA-Z0-9]", "_");
                try {
                    network.add(slotName, dev);
                    LOG.info("[ZeroTier] Added device: " + n.nodeIdHex
                             + " (IPv4=" + (n.ipv4 != null ? n.ipv4.getHostAddress() : "?") + ")");
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "[ZeroTier] Failed to add device " + n.nodeIdHex, e);
                }
            }
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private BZeroTierDevice[] getExistingDevices() {
        List<BZeroTierDevice> devs = new ArrayList<>();
        for (BIComponent child : network.getProperties()) {
            if (child instanceof BZeroTierDevice) {
                devs.add((BZeroTierDevice) child);
            }
        }
        return devs.toArray(new BZeroTierDevice[0]);
    }

    private BZeroTierDevice findDeviceById(BZeroTierDevice[] devs, String id) {
        for (BZeroTierDevice d : devs) {
            if (id.equals(d.getZtNodeId())) return d;
        }
        return null;
    }

    private static String subnet(byte[] addr) {
        return (addr[0] & 0xFF) + "." + (addr[1] & 0xFF) + "." + (addr[2] & 0xFF);
    }

    private static InetAddress parseInet(String ip) {
        try { return InetAddress.getByName(ip); } catch (Exception e) { return null; }
    }

    // =========================================================================
    // Inner types
    // =========================================================================

    /** Intermediate holder for discovered peer information. */
    private static class DiscoveredNode {
        final String      nodeIdHex;
        final InetAddress ipv4;
        final InetAddress ipv6;
        final String      mac;
        final int         latencyMs;
        final boolean     direct;

        DiscoveredNode(String nodeIdHex, InetAddress ipv4, InetAddress ipv6,
                       String mac, int latencyMs, boolean direct) {
            this.nodeIdHex = nodeIdHex;
            this.ipv4      = ipv4;
            this.ipv6      = ipv6;
            this.mac       = mac;
            this.latencyMs = latencyMs;
            this.direct    = direct;
        }
    }
}

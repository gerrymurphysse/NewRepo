package com.zerotier.niagara;

import com.zerotier.sockets.ZeroTierEventListener;
import com.zerotier.sockets.ZeroTierNative;
import com.zerotier.sockets.ZeroTierNode;

import java.net.InetAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * ZeroTierNodeManager
 *
 * Manages the lifecycle of the embedded ZeroTier node (via libzt).
 * No separate ZeroTier daemon or installation is required — libzt
 * embeds the full ZeroTier protocol stack via JNI.
 *
 * Lifecycle:
 *   1. configure()  — set storage path, port, network ID
 *   2. start()      — starts the ZT node and joins the network
 *   3. waitReady()  — blocks until transport is ready (IP assigned)
 *   4. ... use ZeroTierSocket for connections ...
 *   5. stop()       — cleanly shuts down the node
 *
 * Thread safety: all public methods are synchronised or use atomics.
 */
public class ZeroTierNodeManager implements ZeroTierEventListener {

    // ---- ZeroTier event codes (from ZeroTierNative) -------------------------
    public static final int ZTS_EVENT_NODE_ONLINE        = 200;
    public static final int ZTS_EVENT_NODE_OFFLINE       = 201;
    public static final int ZTS_EVENT_NODE_DOWN          = 202;
    public static final int ZTS_EVENT_NETWORK_OK         = 210;
    public static final int ZTS_EVENT_NETWORK_ACCESS_DENIED = 211;
    public static final int ZTS_EVENT_NETWORK_NOT_FOUND  = 212;
    public static final int ZTS_EVENT_NETWORK_READY_IP4  = 220;
    public static final int ZTS_EVENT_NETWORK_READY_IP6  = 221;
    public static final int ZTS_EVENT_PEER_DIRECT        = 230;
    public static final int ZTS_EVENT_PEER_RELAY         = 231;
    public static final int ZTS_EVENT_PEER_PATH_DEAD     = 232;
    // -------------------------------------------------------------------------

    private static final Logger LOG = Logger.getLogger(ZeroTierNodeManager.class.getName());

    /** Default startup timeout in seconds. */
    private static final int DEFAULT_TIMEOUT_SECS = 60;

    private final ZeroTierNode node = new ZeroTierNode();

    private String  storagePath = System.getProperty("user.home") + "/.zerotier-niagara";
    private long    networkId   = 0L;
    private short   servicePort = 9994;
    private int     timeoutSecs = DEFAULT_TIMEOUT_SECS;

    private final AtomicBoolean nodeOnline      = new AtomicBoolean(false);
    private final AtomicBoolean networkReady    = new AtomicBoolean(false);
    private final AtomicBoolean running         = new AtomicBoolean(false);

    private final CountDownLatch nodeOnlineLatch   = new CountDownLatch(1);
    private final CountDownLatch networkReadyLatch = new CountDownLatch(1);

    /** Listener for higher-level events (e.g. BZeroTierNetwork). */
    private volatile NodeEventListener eventListener;

    // =========================================================================
    // Configuration (call before start())
    // =========================================================================

    /**
     * Path where ZeroTier stores its identity, peer cache and network config.
     * The directory will be created if absent.  The identity is preserved
     * across restarts so the node ID remains stable.
     */
    public synchronized void setStoragePath(String path) {
        this.storagePath = path;
    }

    /**
     * Hex string (16 chars) or long value of the ZeroTier network to join.
     * Example: "a09acf0233cebb97"
     */
    public synchronized void setNetworkId(String hexNetworkId) {
        this.networkId = Long.parseUnsignedLong(hexNetworkId.trim(), 16);
    }

    public synchronized void setNetworkId(long networkId) {
        this.networkId = networkId;
    }

    /** UDP port for ZeroTier traffic.  0 = random.  Default 9994. */
    public synchronized void setServicePort(short port) {
        this.servicePort = port;
    }

    public synchronized void setTimeoutSecs(int secs) {
        this.timeoutSecs = secs;
    }

    public synchronized void setEventListener(NodeEventListener listener) {
        this.eventListener = listener;
    }

    // =========================================================================
    // Lifecycle
    // =========================================================================

    /**
     * Starts the ZeroTier node and joins the configured network.
     * Returns immediately; call {@link #waitForNetworkReady()} to block
     * until an IP address has been assigned.
     *
     * @throws IllegalStateException if already running or networkId not set
     */
    public synchronized void start() {
        if (running.get()) {
            LOG.warning("[ZeroTier] start() called but already running");
            return;
        }
        if (networkId == 0L) {
            throw new IllegalStateException("ZeroTier networkId must be set before start()");
        }

        // Ensure JNI native is loaded before any ZeroTierNative calls
        NativeLibLoader.ensureLoaded();

        LOG.info("[ZeroTier] Initialising node — storage: " + storagePath
                 + ", networkId: " + Long.toHexString(networkId));

        java.io.File storageDir = new java.io.File(storagePath);
        if (!storageDir.exists()) {
            storageDir.mkdirs();
        }

        // Configure node BEFORE start()
        node.initFromStorage(storagePath);
        node.initSetPort(servicePort);
        node.initAllowPeerCache(true);
        node.initAllowNetworkCache(true);
        node.initAllowIdCache(true);
        node.initSetEventHandler(this);

        int rc = node.start();
        if (rc != ZeroTierNative.ZTS_ERR_OK) {
            throw new RuntimeException("[ZeroTier] node.start() failed with code " + rc);
        }
        running.set(true);
        LOG.info("[ZeroTier] Node started, waiting for online event...");
    }

    /**
     * Blocks until the node is online AND has been assigned an IP on the
     * target network.  Returns true if ready within the configured timeout.
     */
    public boolean waitForNetworkReady() throws InterruptedException {
        LOG.info("[ZeroTier] Waiting for node online (timeout " + timeoutSecs + "s)...");
        if (!nodeOnlineLatch.await(timeoutSecs, TimeUnit.SECONDS)) {
            LOG.warning("[ZeroTier] Timed out waiting for node online");
            return false;
        }

        LOG.info("[ZeroTier] Node online, joining network " + Long.toHexString(networkId));
        int rc = node.join(networkId);
        if (rc != ZeroTierNative.ZTS_ERR_OK) {
            LOG.warning("[ZeroTier] join() returned code " + rc);
        }

        LOG.info("[ZeroTier] Waiting for network transport ready...");
        if (!networkReadyLatch.await(timeoutSecs, TimeUnit.SECONDS)) {
            LOG.warning("[ZeroTier] Timed out waiting for network ready");
            return false;
        }

        LOG.info("[ZeroTier] Network ready — nodeId: " + Long.toHexString(node.getId())
                 + ", IPv4: " + getIPv4Address());
        return true;
    }

    /**
     * Stops the ZeroTier node cleanly.
     */
    public synchronized void stop() {
        if (!running.getAndSet(false)) return;
        LOG.info("[ZeroTier] Stopping node...");
        node.stop();
        nodeOnline.set(false);
        networkReady.set(false);
        LOG.info("[ZeroTier] Node stopped.");
    }

    // =========================================================================
    // Node / network state queries
    // =========================================================================

    /** Returns true if the node is online and the network transport is ready. */
    public boolean isReady() {
        return nodeOnline.get() && networkReady.get();
    }

    /** Returns this node's 40-bit ZeroTier node ID as a hex string. */
    public String getNodeIdHex() {
        return Long.toHexString(node.getId());
    }

    /** Returns the assigned IPv4 address on the joined network, or null. */
    public InetAddress getIPv4Address() {
        try {
            return node.getIPv4Address(networkId);
        } catch (Exception e) {
            return null;
        }
    }

    /** Returns the assigned IPv6 address on the joined network, or null. */
    public InetAddress getIPv6Address() {
        try {
            return node.getIPv6Address(networkId);
        } catch (Exception e) {
            return null;
        }
    }

    /** Returns MAC address assigned to this node on the network. */
    public String getMACAddress() {
        try {
            return node.getMACAddress(networkId);
        } catch (Exception e) {
            return null;
        }
    }

    /** Returns the long network ID. */
    public long getNetworkId() {
        return networkId;
    }

    // =========================================================================
    // ZeroTierEventListener
    // =========================================================================

    @Override
    public void onZeroTierEvent(long id, int eventCode) {
        LOG.fine("[ZeroTier] Event: " + eventCode + " (id=" + Long.toHexString(id) + ")");

        switch (eventCode) {
            case ZTS_EVENT_NODE_ONLINE:
                nodeOnline.set(true);
                nodeOnlineLatch.countDown();
                notifyListener(NodeEvent.NODE_ONLINE, id, eventCode);
                break;

            case ZTS_EVENT_NODE_OFFLINE:
                nodeOnline.set(false);
                notifyListener(NodeEvent.NODE_OFFLINE, id, eventCode);
                break;

            case ZTS_EVENT_NODE_DOWN:
                nodeOnline.set(false);
                notifyListener(NodeEvent.NODE_OFFLINE, id, eventCode);
                break;

            case ZTS_EVENT_NETWORK_READY_IP4:
            case ZTS_EVENT_NETWORK_READY_IP6:
                if (!networkReady.getAndSet(true)) {
                    networkReadyLatch.countDown();
                    notifyListener(NodeEvent.NETWORK_READY, id, eventCode);
                }
                break;

            case ZTS_EVENT_NETWORK_ACCESS_DENIED:
                LOG.warning("[ZeroTier] Network access denied for network " + Long.toHexString(id));
                notifyListener(NodeEvent.NETWORK_ACCESS_DENIED, id, eventCode);
                break;

            case ZTS_EVENT_NETWORK_NOT_FOUND:
                LOG.warning("[ZeroTier] Network not found: " + Long.toHexString(id));
                notifyListener(NodeEvent.NETWORK_NOT_FOUND, id, eventCode);
                break;

            case ZTS_EVENT_PEER_DIRECT:
                LOG.fine("[ZeroTier] Direct peer path to " + Long.toHexString(id));
                notifyListener(NodeEvent.PEER_DIRECT, id, eventCode);
                break;

            case ZTS_EVENT_PEER_RELAY:
                LOG.fine("[ZeroTier] Relayed peer path to " + Long.toHexString(id));
                notifyListener(NodeEvent.PEER_RELAY, id, eventCode);
                break;

            case ZTS_EVENT_PEER_PATH_DEAD:
                LOG.fine("[ZeroTier] Peer path dead to " + Long.toHexString(id));
                notifyListener(NodeEvent.PEER_PATH_DEAD, id, eventCode);
                break;

            default:
                // Unknown / informational event
                break;
        }
    }

    private void notifyListener(NodeEvent event, long id, int code) {
        NodeEventListener l = eventListener;
        if (l != null) {
            try {
                l.onNodeEvent(event, id, code);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "[ZeroTier] Event listener threw exception", e);
            }
        }
    }

    // =========================================================================
    // Inner types
    // =========================================================================

    /** High-level node events surfaced to Niagara components. */
    public enum NodeEvent {
        NODE_ONLINE,
        NODE_OFFLINE,
        NETWORK_READY,
        NETWORK_ACCESS_DENIED,
        NETWORK_NOT_FOUND,
        PEER_DIRECT,
        PEER_RELAY,
        PEER_PATH_DEAD
    }

    /** Listener interface for higher-level event consumers. */
    public interface NodeEventListener {
        void onNodeEvent(NodeEvent event, long id, int rawCode);
    }
}

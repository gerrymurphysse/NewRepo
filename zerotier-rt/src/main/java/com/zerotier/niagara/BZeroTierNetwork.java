package com.zerotier.niagara;

import com.zerotier.niagara.ZeroTierNodeManager.NodeEvent;
import com.zerotier.niagara.ZeroTierNodeManager.NodeEventListener;

import javax.baja.nre.annotations.NiagaraAction;
import javax.baja.nre.annotations.NiagaraProperty;
import javax.baja.nre.annotations.NiagaraType;
import javax.baja.sys.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * BZeroTierNetwork
 *
 * The top-level Niagara N4 component representing a ZeroTier virtual network.
 *
 * This component manages a single ZeroTier node (via the embedded libzt library)
 * and the connection to one ZeroTier network.  No ZeroTier client installation
 * is required on the host system — the full ZeroTier protocol stack is bundled
 * as a native JNI library inside this module.
 *
 * <h3>Configuration</h3>
 * <ul>
 *   <li>{@code networkId}    — 16-character hex network ID (e.g. a09acf0233cebb97)</li>
 *   <li>{@code storagePath}  — directory for ZT identity / peer cache</li>
 *   <li>{@code servicePort}  — UDP port for ZT traffic (default 9994, 0 = random)</li>
 *   <li>{@code timeoutSecs}  — seconds to wait for network readiness at startup</li>
 * </ul>
 *
 * <h3>Usage in Niagara</h3>
 * <ol>
 *   <li>Add {@code BZeroTierNetwork} to a station.</li>
 *   <li>Set {@code networkId} to your ZeroTier network ID.</li>
 *   <li>Optionally adjust {@code storagePath} and {@code servicePort}.</li>
 *   <li>Enable the component (or invoke {@code start}).</li>
 *   <li>Once {@code status} shows "Ready", invoke {@code discoverNodes} to
 *       populate child {@link BZeroTierDevice} components.</li>
 * </ol>
 *
 * <h3>Node discovery</h3>
 * Network discovery is intentionally disabled — you supply the network ID
 * directly.  Node (peer) discovery within the joined network is performed
 * by {@link BZeroTierDiscovery} when you invoke the {@code discoverNodes}
 * action or enable {@code autoDiscover}.
 */
@NiagaraType
public class BZeroTierNetwork
        extends BComponent
        implements NodeEventListener {

    /*
     * Niagara slot declarations.
     *
     * In Niagara N4 the slot descriptor pattern requires declaring every
     * property and action as a public static final field.  The actual
     * slot objects are created by the Niagara tooling from these constants
     * and the @Niagara* annotations.  We follow the generated-code
     * convention here so the module compiles against the N4 SDK.
     */

    // ---- Properties ---------------------------------------------------------

    /** ZeroTier network identifier (16-character hex). */
    @NiagaraProperty(
        name        = "networkId",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")",
        facets      = "BFacets.make(BString.DEFAULT)"
    )
    public static final Property networkId = newProperty(0,
            BString.make(""), BFacets.make(BString.DEFAULT));

    /** Path where ZeroTier stores its identity, peer cache and network config. */
    @NiagaraProperty(
        name        = "storagePath",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")"
    )
    public static final Property storagePath = newProperty(0,
            BString.make(""), null);

    /** UDP port for ZeroTier traffic.  0 = random; default 9994. */
    @NiagaraProperty(
        name        = "servicePort",
        type        = "baja:Integer",
        defaultValue = "BInteger.make(9994)"
    )
    public static final Property servicePort = newProperty(0,
            BInteger.make(9994), null);

    /** Timeout in seconds for node/network startup. */
    @NiagaraProperty(
        name        = "timeoutSecs",
        type        = "baja:Integer",
        defaultValue = "BInteger.make(60)"
    )
    public static final Property timeoutSecs = newProperty(0,
            BInteger.make(60), null);

    /** If true, run node discovery automatically after network is ready. */
    @NiagaraProperty(
        name        = "autoDiscover",
        type        = "baja:Boolean",
        defaultValue = "BBoolean.make(false)"
    )
    public static final Property autoDiscover = newProperty(0,
            BBoolean.make(false), null);

    // ---- Read-only status properties ----------------------------------------

    /** Current operational status. */
    @NiagaraProperty(
        name        = "ztStatus",
        type        = "baja:String",
        defaultValue = "BString.make(\"Idle\")",
        flags       = Flags.READONLY | Flags.SUMMARY
    )
    public static final Property ztStatus = newProperty(0,
            BString.make("Idle"), BFacets.makeReadonly());

    /** This node's ZeroTier node ID (populated after start). */
    @NiagaraProperty(
        name        = "nodeId",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")",
        flags       = Flags.READONLY | Flags.SUMMARY
    )
    public static final Property nodeId = newProperty(0,
            BString.make(""), BFacets.makeReadonly());

    /** Assigned IPv4 address on the ZeroTier network. */
    @NiagaraProperty(
        name        = "assignedIPv4",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")",
        flags       = Flags.READONLY
    )
    public static final Property assignedIPv4 = newProperty(0,
            BString.make(""), BFacets.makeReadonly());

    /** Assigned IPv6 address on the ZeroTier network. */
    @NiagaraProperty(
        name        = "assignedIPv6",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")",
        flags       = Flags.READONLY
    )
    public static final Property assignedIPv6 = newProperty(0,
            BString.make(""), BFacets.makeReadonly());

    // ---- Actions ------------------------------------------------------------

    /** Starts the ZeroTier node and joins the configured network. */
    @NiagaraAction(name = "start")
    public static final Action start = newAction(0, null, null);

    /** Stops the ZeroTier node. */
    @NiagaraAction(name = "stop")
    public static final Action stop = newAction(0, null, null);

    /** Discovers active nodes on the joined ZeroTier network. */
    @NiagaraAction(name = "discoverNodes")
    public static final Action discoverNodes = newAction(0, null, null);

    // =========================================================================
    // Instance state
    // =========================================================================

    private static final Logger LOG = Logger.getLogger(BZeroTierNetwork.class.getName());

    private ZeroTierNodeManager nodeManager;
    private BZeroTierDiscovery  discoveryService;

    // =========================================================================
    // BComponent lifecycle
    // =========================================================================

    @Override
    public void started() throws Exception {
        super.started();
        if (getNetworkId().isEmpty()) {
            setZtStatus("Not configured — set networkId");
            return;
        }
        doStart();
    }

    @Override
    public void stopped() throws Exception {
        doStop();
        super.stopped();
    }

    // =========================================================================
    // Action handlers
    // =========================================================================

    public void doStart() {
        try {
            String netId  = getNetworkId().trim();
            String stPath = getStoragePath().trim();
            if (stPath.isEmpty()) {
                stPath = System.getProperty("user.home") + "/.zerotier-niagara/" + netId;
            }

            nodeManager = new ZeroTierNodeManager();
            nodeManager.setNetworkId(netId);
            nodeManager.setStoragePath(stPath);
            nodeManager.setServicePort((short) getServicePort());
            nodeManager.setTimeoutSecs(getTimeoutSecs());
            nodeManager.setEventListener(this);

            setZtStatus("Starting...");
            nodeManager.start();

            // Wait for readiness on a daemon thread so we don't block the
            // Niagara station thread.
            Thread waitThread = new Thread(() -> {
                try {
                    boolean ready = nodeManager.waitForNetworkReady();
                    if (ready) {
                        refreshStatusProperties();
                        setZtStatus("Ready");
                        LOG.info("[ZeroTier] Network ready — " + nodeManager.getNodeIdHex());
                        if (getAutoDiscover()) {
                            doDiscoverNodes();
                        }
                    } else {
                        setZtStatus("Timeout — check network ID and ZT connectivity");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    setZtStatus("Interrupted during startup");
                }
            }, "zerotier-startup");
            waitThread.setDaemon(true);
            waitThread.start();

        } catch (Exception e) {
            LOG.log(Level.SEVERE, "[ZeroTier] Failed to start", e);
            setZtStatus("Error: " + e.getMessage());
        }
    }

    public void doStop() {
        if (nodeManager != null) {
            nodeManager.stop();
            nodeManager = null;
        }
        setZtStatus("Stopped");
    }

    public void doDiscoverNodes() {
        if (nodeManager == null || !nodeManager.isReady()) {
            LOG.warning("[ZeroTier] discoverNodes called but network not ready");
            return;
        }
        if (discoveryService == null) {
            discoveryService = new BZeroTierDiscovery(this, nodeManager);
        }
        discoveryService.discover();
    }

    // =========================================================================
    // NodeEventListener
    // =========================================================================

    @Override
    public void onNodeEvent(NodeEvent event, long id, int rawCode) {
        switch (event) {
            case NODE_ONLINE:
                setZtStatus("Node online — joining network...");
                break;
            case NODE_OFFLINE:
                setZtStatus("Node offline");
                break;
            case NETWORK_READY:
                refreshStatusProperties();
                setZtStatus("Ready");
                break;
            case NETWORK_ACCESS_DENIED:
                setZtStatus("Access denied to network " + Long.toHexString(id));
                break;
            case NETWORK_NOT_FOUND:
                setZtStatus("Network not found: " + Long.toHexString(id));
                break;
            case PEER_DIRECT:
            case PEER_RELAY:
            case PEER_PATH_DEAD:
                // Peer events — optionally update discovered device status
                updatePeerStatus(id, event);
                break;
        }
    }

    // =========================================================================
    // Property accessors (generated from slot constants above)
    // =========================================================================

    public String getNetworkId()   { return ((BString) get(networkId)).getString(); }
    public String getStoragePath() { return ((BString) get(storagePath)).getString(); }
    public int    getServicePort() { return ((BInteger) get(servicePort)).getInt(); }
    public int    getTimeoutSecs() { return ((BInteger) get(timeoutSecs)).getInt(); }
    public boolean getAutoDiscover(){ return ((BBoolean) get(autoDiscover)).getBoolean(); }

    /** Returns the live ZeroTierNodeManager, or null if not started. */
    public ZeroTierNodeManager getNodeManager() {
        return nodeManager;
    }

    // =========================================================================
    // Private helpers
    // =========================================================================

    private void setZtStatus(String msg) {
        try {
            set(ztStatus, BString.make(msg));
        } catch (Exception e) {
            LOG.log(Level.FINE, "Could not set ztStatus", e);
        }
    }

    private void refreshStatusProperties() {
        if (nodeManager == null) return;
        try {
            set(nodeId, BString.make(nodeManager.getNodeIdHex()));
            java.net.InetAddress ip4 = nodeManager.getIPv4Address();
            java.net.InetAddress ip6 = nodeManager.getIPv6Address();
            set(assignedIPv4, BString.make(ip4 != null ? ip4.getHostAddress() : ""));
            set(assignedIPv6, BString.make(ip6 != null ? ip6.getHostAddress() : ""));
        } catch (Exception e) {
            LOG.log(Level.FINE, "Could not refresh status properties", e);
        }
    }

    private void updatePeerStatus(long peerId, NodeEvent event) {
        // Walk child BZeroTierDevice slots and update status for matching peer
        BIComponent[] children = getProperties();
        for (BIComponent child : children) {
            if (child instanceof BZeroTierDevice) {
                BZeroTierDevice dev = (BZeroTierDevice) child;
                if (dev.getZtNodeIdLong() == peerId) {
                    dev.updateConnectivity(event);
                }
            }
        }
    }
}

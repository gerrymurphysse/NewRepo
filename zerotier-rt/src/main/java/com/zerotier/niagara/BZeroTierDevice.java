package com.zerotier.niagara;

import com.zerotier.niagara.ZeroTierNodeManager.NodeEvent;
import com.zerotier.sockets.ZeroTierSocket;

import javax.baja.nre.annotations.NiagaraAction;
import javax.baja.nre.annotations.NiagaraProperty;
import javax.baja.nre.annotations.NiagaraType;
import javax.baja.sys.*;
import java.io.IOException;
import java.net.InetAddress;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * BZeroTierDevice
 *
 * Represents a single remote node discovered (or manually configured) on
 * the ZeroTier virtual network.
 *
 * Each instance is a child of {@link BZeroTierNetwork} and corresponds to
 * one ZeroTier peer identified by its 10-digit hex node ID.
 *
 * <h3>Properties</h3>
 * <ul>
 *   <li>{@code ztNodeId}    — the remote node's 40-bit ZeroTier ID (hex)</li>
 *   <li>{@code ipv4Address} — assigned IPv4 on the virtual network</li>
 *   <li>{@code ipv6Address} — assigned IPv6 on the virtual network</li>
 *   <li>{@code macAddress}  — ZeroTier MAC address</li>
 *   <li>{@code connectivity}— Direct / Relayed / Unknown</li>
 *   <li>{@code latencyMs}   — last reported round-trip latency (0 = unknown)</li>
 *   <li>{@code enabled}     — when false the device is skipped by polling</li>
 * </ul>
 *
 * <h3>Connecting</h3>
 * Use {@link #openSocket(int)} to obtain a {@link ZeroTierSocket} connected to
 * a given TCP port on this device.  The socket uses the ZeroTier virtual NIC
 * so traffic is always end-to-end encrypted, regardless of the underlying
 * physical network.
 */
@NiagaraType
public class BZeroTierDevice extends BComponent {

    // ---- Properties ---------------------------------------------------------

    @NiagaraProperty(
        name        = "ztNodeId",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")",
        flags       = Flags.SUMMARY
    )
    public static final Property ztNodeId = newProperty(0,
            BString.make(""), null);

    @NiagaraProperty(
        name        = "ipv4Address",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")",
        flags       = Flags.SUMMARY
    )
    public static final Property ipv4Address = newProperty(0,
            BString.make(""), null);

    @NiagaraProperty(
        name        = "ipv6Address",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")"
    )
    public static final Property ipv6Address = newProperty(0,
            BString.make(""), null);

    @NiagaraProperty(
        name        = "macAddress",
        type        = "baja:String",
        defaultValue = "BString.make(\"\")"
    )
    public static final Property macAddress = newProperty(0,
            BString.make(""), null);

    @NiagaraProperty(
        name        = "connectivity",
        type        = "baja:String",
        defaultValue = "BString.make(\"Unknown\")",
        flags       = Flags.READONLY | Flags.SUMMARY
    )
    public static final Property connectivity = newProperty(0,
            BString.make("Unknown"), BFacets.makeReadonly());

    @NiagaraProperty(
        name        = "latencyMs",
        type        = "baja:Integer",
        defaultValue = "BInteger.make(0)",
        flags       = Flags.READONLY
    )
    public static final Property latencyMs = newProperty(0,
            BInteger.make(0), BFacets.makeReadonly());

    @NiagaraProperty(
        name        = "enabled",
        type        = "baja:Boolean",
        defaultValue = "BBoolean.make(true)"
    )
    public static final Property enabled = newProperty(0,
            BBoolean.make(true), null);

    // ---- Actions ------------------------------------------------------------

    /** Tests connectivity to this device by opening a ZeroTier socket on port 9993. */
    @NiagaraAction(name = "ping")
    public static final Action ping = newAction(0, null, null);

    // =========================================================================

    private static final Logger LOG = Logger.getLogger(BZeroTierDevice.class.getName());

    // =========================================================================
    // Factory / population
    // =========================================================================

    /**
     * Creates and populates a BZeroTierDevice from discovery data.
     *
     * @param nodeIdHex   40-bit ZT node ID as hex string (e.g. "deadbeef01")
     * @param ipv4        assigned IPv4 on the ZT network, or null
     * @param ipv6        assigned IPv6 on the ZT network, or null
     * @param mac         ZT MAC address string, or null
     * @param latency     last measured round-trip latency in ms (0 = unknown)
     * @param directPath  true if a direct (non-relayed) path exists
     */
    public static BZeroTierDevice create(
            String nodeIdHex,
            InetAddress ipv4,
            InetAddress ipv6,
            String mac,
            int latency,
            boolean directPath) {

        BZeroTierDevice dev = new BZeroTierDevice();
        dev.set(ztNodeId,    BString.make(nodeIdHex));
        dev.set(ipv4Address, BString.make(ipv4 != null ? ipv4.getHostAddress() : ""));
        dev.set(ipv6Address, BString.make(ipv6 != null ? ipv6.getHostAddress() : ""));
        dev.set(macAddress,  BString.make(mac  != null ? mac : ""));
        dev.set(latencyMs,   BInteger.make(latency));
        dev.set(connectivity, BString.make(directPath ? "Direct" : "Relayed"));
        return dev;
    }

    // =========================================================================
    // Public API — socket access
    // =========================================================================

    /**
     * Opens a TCP {@link ZeroTierSocket} connected to the given port on this device.
     *
     * The caller is responsible for closing the returned socket.
     *
     * @param port TCP port to connect to
     * @return connected ZeroTierSocket
     * @throws IOException if the connection fails
     * @throws IllegalStateException if no IPv4 address is available for this device
     */
    public ZeroTierSocket openSocket(int port) throws IOException {
        String addr = getIpv4Address();
        if (addr == null || addr.isEmpty()) {
            addr = getIpv6Address();
        }
        if (addr == null || addr.isEmpty()) {
            throw new IllegalStateException(
                "No ZeroTier IP address available for node " + getZtNodeId());
        }
        ZeroTierSocket sock = new ZeroTierSocket(addr, port);
        LOG.info("[ZeroTier] Opened socket to " + addr + ":" + port
                 + " (node " + getZtNodeId() + ")");
        return sock;
    }

    // =========================================================================
    // Action handlers
    // =========================================================================

    public void doPing() {
        Thread t = new Thread(() -> {
            try {
                String addr = getIpv4Address();
                if (addr == null || addr.isEmpty()) {
                    LOG.warning("[ZeroTier] Ping: no IP for " + getZtNodeId());
                    return;
                }
                long t0 = System.currentTimeMillis();
                // Use ZeroTierSocket ICMP-style check on ZT peer port 9993
                try (ZeroTierSocket s = new ZeroTierSocket(addr, 9993)) {
                    long rtt = System.currentTimeMillis() - t0;
                    set(latencyMs, BInteger.make((int) rtt));
                    set(connectivity, BString.make("Direct"));
                    LOG.info("[ZeroTier] Ping to " + addr + " RTT=" + rtt + "ms");
                }
            } catch (Exception e) {
                LOG.log(Level.FINE, "[ZeroTier] Ping failed", e);
                set(connectivity, BString.make("Unreachable"));
            }
        }, "zt-ping-" + getZtNodeId());
        t.setDaemon(true);
        t.start();
    }

    // =========================================================================
    // Status update from peer events
    // =========================================================================

    /**
     * Called by {@link BZeroTierNetwork} when ZeroTier reports a path change
     * for this peer.
     */
    public void updateConnectivity(NodeEvent event) {
        switch (event) {
            case PEER_DIRECT:
                set(connectivity, BString.make("Direct"));
                break;
            case PEER_RELAY:
                set(connectivity, BString.make("Relayed"));
                break;
            case PEER_PATH_DEAD:
                set(connectivity, BString.make("Path Dead"));
                break;
            default:
                break;
        }
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    public String  getZtNodeId()    { return ((BString)  get(ztNodeId)).getString(); }
    public String  getIpv4Address() { return ((BString)  get(ipv4Address)).getString(); }
    public String  getIpv6Address() { return ((BString)  get(ipv6Address)).getString(); }
    public String  getMacAddress()  { return ((BString)  get(macAddress)).getString(); }
    public String  getConnectivity(){ return ((BString)  get(connectivity)).getString(); }
    public int     getLatencyMs()   { return ((BInteger) get(latencyMs)).getInt(); }
    public boolean isEnabled()      { return ((BBoolean) get(enabled)).getBoolean(); }

    /**
     * Returns the ZeroTier node ID as a long (for event matching).
     * Returns 0 if the stored hex string is empty or unparseable.
     */
    public long getZtNodeIdLong() {
        try {
            String hex = getZtNodeId().trim();
            return hex.isEmpty() ? 0L : Long.parseUnsignedLong(hex, 16);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}

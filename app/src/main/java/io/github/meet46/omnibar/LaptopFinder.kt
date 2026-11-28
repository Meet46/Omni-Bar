package io.github.meet46.omnibar

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** A receiver found on the current network. */
data class FoundLaptop(val ip: String, val host: String)

/** A receiver's answer to "OMNI?": where it can be reached (no PIN in it). */
data class DiscoveryReply(val host: String, val port: Int, val ipv4: List<String>, val ipv6: List<String>)

/** Find my laptop's rules (pure, unit-tested). */
object LaptopFinderRules {

    /** Never scan more than a /24 (254 addresses) around the phone. */
    const val MIN_PREFIX = 24

    /**
     * Every other host address in the phone's subnet ([phoneIp] / [prefix]), nearest first;
     * subnets bigger than a /24 are narrowed to the phone's /24. Empty for a malformed address.
     */
    fun hosts(phoneIp: String, prefix: Int): List<String> {
        val parts = phoneIp.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 } || prefix !in 1..32) return emptyList()
        val bits = maxOf(prefix, MIN_PREFIX)
        if (bits >= 31) return emptyList()
        val ip = parts.fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
        val mask = (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        val network = ip and mask
        val broadcast = network or (mask.inv() and 0xFFFFFFFFL)
        return ((network + 1) until broadcast)
            .filter { it != ip }
            .sortedBy { kotlin.math.abs(it - ip) }
            .map { listOf(it shr 24, (it shr 16) and 0xFF, (it shr 8) and 0xFF, it and 0xFF).joinToString(".") }
    }

    /** Whether an answer's Server header is an Omni-Bar receiver ("OmniReceiver/5.0 Python/3.15"). */
    fun isReceiver(serverHeader: String?): Boolean = PcBridgeRules.scriptVersion(serverHeader) > 0

    /** Of the receivers that accepted the PIN, the one with the laptop's known name, else the first. */
    fun pick(found: List<FoundLaptop>, knownHost: String?): FoundLaptop? =
        found.firstOrNull { knownHost != null && it.host.equals(knownHost, ignoreCase = true) } ?: found.firstOrNull()

    /** A discovery answer, or null for anything else (or another receiver port). */
    fun parseReply(text: String, port: Int): DiscoveryReply? = try {
        val json = JSONObject(text)
        val replyPort = json.optInt("port", -1)
        if (json.optInt("omni", 0) <= 0 || replyPort != port) {
            null
        } else {
            fun list(key: String) = json.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            DiscoveryReply(json.optString("host"), replyPort, list("ipv4"), list("ipv6"))
        }
    } catch (_: Exception) {
        null
    }

    /**
     * The reply's addresses the phone can reach, best first: IPv4 on the phone's subnet (it
     * stays put; on the phone's own hotspot the IPv6 prefix is the mobile network's and changes
     * whenever it reconnects), then IPv6 on the phone's own /64 (iPhone hotspots are IPv6-only),
     * then the address the answer came from.
     */
    fun candidates(reply: DiscoveryReply, phoneIpv6Prefixes: List<String>, phoneIpv4: String?, phoneIpv4Prefix: Int, sender: String?): List<String> {
        val v6 = reply.ipv6.filter { ip -> phoneIpv6Prefixes.any { prefix -> ipv6Prefix64(ip) == prefix } }
        val v4 = if (phoneIpv4 == null) {
            emptyList()
        } else {
            reply.ipv4.filter { sameIpv4Subnet(it, phoneIpv4, phoneIpv4Prefix) }
        }
        return (v4 + v6 + listOfNotNull(sender?.takeUnless { it.startsWith("fe80", ignoreCase = true) })).distinct()
    }

    /** The first four groups of an IPv6 address ("2001:db8:42:4172"), lower case; null if it isn't one. */
    fun ipv6Prefix64(ip: String): String? = try {
        val address = InetAddress.getByName(ip.substringBefore('%'))
        if (address !is Inet6Address) {
            null
        } else {
            val b = address.address
            (0 until 4).joinToString(":") { i -> Integer.toHexString(((b[2 * i].toInt() and 0xFF) shl 8) or (b[2 * i + 1].toInt() and 0xFF)) }
        }
    } catch (_: Exception) {
        null
    }

    fun sameIpv4Subnet(a: String, b: String, prefix: Int): Boolean {
        fun toLong(ip: String): Long? = ip.split(".").takeIf { it.size == 4 }?.mapNotNull { it.toIntOrNull()?.takeIf { v -> v in 0..255 } }
            ?.takeIf { it.size == 4 }?.fold(0L) { acc, v -> (acc shl 8) or v.toLong() }
        val x = toLong(a) ?: return false
        val y = toLong(b) ?: return false
        if (prefix !in 0..32) return false
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return (x and mask) == (y and mask)
    }
}

/**
 * Find my laptop: when the saved address doesn't answer (another Wi-Fi or a hotspot gives the
 * laptop a new address), looks for the receiver on the current network.
 *  1. Asks "OMNI?" over UDP on the receiver's port (IPv6 all-nodes multicast, and IPv4 broadcast):
 *     receivers v5.1+ answer with their addresses. Works on IPv6-only networks (iPhone hotspots).
 *  2. Older receivers, or no answer: every address of the phone's IPv4 subnet gets GET /ping
 *     WITHOUT the PIN; only one that answers as an Omni-Bar receiver (Server header) counts.
 * Only the candidates are then asked with the PIN, so the PIN never goes to other devices.
 * At most one scan at a time, and the automatic path not again within 20 s.
 */
object LaptopFinder {

    private const val TAG = "OmniFinder"
    private const val PARALLEL = 24
    private const val CONNECT_MS = 400L
    private const val READ_MS = 1500L
    private const val MIN_INTERVAL_MS = 20_000L
    private const val ASK_WAIT_MS = 1200L
    private const val ASK_SLICE_MS = 250
    private const val PIN_HEADER = "X-Omni-Pin"
    private val ASK = "OMNI?".toByteArray()
    private val ALL_NODES = byteArrayOf(0xff.toByte(), 0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x01)

    private val mutex = Mutex()
    @Volatile private var lastScanAt = 0L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(READ_MS, TimeUnit.MILLISECONDS)
            .callTimeout(READ_MS + CONNECT_MS, TimeUnit.MILLISECONDS)
            // A connection left over from a receiver that restarted is retried on a fresh one.
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Scans now (the dashboard button). Null when nothing answered with this PIN. */
    suspend fun findNow(context: Context, port: Int, pin: String): FoundLaptop? = mutex.withLock { scan(context, port, pin) }

    /** Like [findNow], but skipped (null) when a scan ran in the last 20 s (the automatic path). */
    suspend fun find(context: Context, port: Int, pin: String): FoundLaptop? = mutex.withLock {
        if (SystemClock.elapsedRealtime() - lastScanAt < MIN_INTERVAL_MS) null else scan(context, port, pin)
    }

    /**
     * One local network the phone is on: the Wi-Fi it's connected to, or its own hotspot (then
     * the phone is the network and the laptop is one of its clients). [broadcast]: the subnet's
     * IPv4 broadcast address (a hotspot's; Wi-Fi uses 255.255.255.255).
     */
    private class PhoneNet(
        val iface: String?,
        val ipv4: String?,
        val ipv4Prefix: Int,
        val ipv6Prefixes: List<String>,
        val broadcast: InetAddress? = null,
    )

    private suspend fun scan(context: Context, port: Int, pin: String): FoundLaptop? = withContext(Dispatchers.IO) {
        lastScanAt = SystemClock.elapsedRealtime()
        val nets = phoneNets(context)
        if (nets.isEmpty()) return@withContext null.also { Log.i(TAG, "No Wi-Fi and no hotspot to look on") }
        val prefs = PreferencesManager(context)
        val known = prefs.laptopIp.trim().takeIf { it.isNotEmpty() }?.let { prefs.laptopName(it) }
        val started = SystemClock.elapsedRealtime()

        // 1. Ask "OMNI?" on each network (fast; IPv6 too).
        val fromAnswers = nets.flatMap { net ->
            ask(net, port).flatMap { (reply, sender) ->
                val candidates = LaptopFinderRules.candidates(reply, net.ipv6Prefixes, net.ipv4, net.ipv4Prefix, sender)
                Log.i(TAG, "Answer on ${net.iface} from ${reply.host}: ipv4=${reply.ipv4} ipv6=${reply.ipv6}; trying $candidates")
                candidates.mapNotNull { ip -> acceptsPin(ip, port, pin)?.let { FoundLaptop(ip, it) } }.take(1)
            }
        }
        LaptopFinderRules.pick(fromAnswers, known)?.let {
            Log.i(TAG, "Found by asking in ${SystemClock.elapsedRealtime() - started} ms: ${it.ip}")
            return@withContext it
        }

        // 2. Older receivers: scan each IPv4 subnet (no PIN until one answers as a receiver).
        val hosts = nets.flatMap { net -> net.ipv4?.let { LaptopFinderRules.hosts(it, net.ipv4Prefix) }.orEmpty() }.distinct()
        if (hosts.isEmpty()) return@withContext null.also { Log.i(TAG, "No answer, no IPv4 to scan") }
        val gate = Semaphore(PARALLEL)
        val receivers = coroutineScope {
            hosts.map { ip -> async { gate.withPermit { ip.takeIf { looksLikeReceiver(it, port) } } } }.awaitAll()
        }.filterNotNull()
        val found = receivers.mapNotNull { ip -> acceptsPin(ip, port, pin)?.let { FoundLaptop(ip, it) } }
        LaptopFinderRules.pick(found, known).also {
            Log.i(TAG, "Scan took ${SystemClock.elapsedRealtime() - started} ms: ${receivers.size} receiver(s), found ${it?.ip ?: "none"}")
        }
    }

    /** Sends "OMNI?" (IPv6 all-nodes on the Wi-Fi interface, IPv4 broadcast) and collects answers for 1.2 s. */
    private fun ask(net: PhoneNet, port: Int): List<Pair<DiscoveryReply, String?>> {
        val answers = mutableListOf<Pair<DiscoveryReply, String?>>()
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = ASK_SLICE_MS
                val targets = buildList {
                    val nif = net.iface?.let { runCatching { NetworkInterface.getByName(it) }.getOrNull() }
                    if (nif != null) add(Inet6Address.getByAddress(null, ALL_NODES, nif))
                    if (net.ipv4 != null) add(net.broadcast ?: InetAddress.getByName("255.255.255.255"))
                }
                for (target in targets) {
                    try {
                        socket.send(DatagramPacket(ASK, ASK.size, target, port))
                    } catch (e: Exception) {
                        Log.i(TAG, "Couldn't ask $target: ${e.message}")
                    }
                }
                val deadline = SystemClock.elapsedRealtime() + ASK_WAIT_MS
                val buffer = ByteArray(2048)
                while (SystemClock.elapsedRealtime() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val reply = LaptopFinderRules.parseReply(String(packet.data, 0, packet.length, Charsets.UTF_8), port) ?: continue
                    answers += reply to packet.address?.hostAddress?.substringBefore('%')
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "Asking failed: ${e.javaClass.simpleName}: ${e.message}")
        }
        return answers.distinctBy { it.first }
    }

    private fun looksLikeReceiver(ip: String, port: Int): Boolean = try {
        val request = Request.Builder().url("http://${PcBridgeRules.urlHost(ip)}:$port/ping").get().build()
        client.newCall(request).execute().use { LaptopFinderRules.isReceiver(it.header("Server")) }
    } catch (_: Exception) {
        false
    }

    /** The laptop's name when this receiver accepts [pin], else null. */
    private fun acceptsPin(ip: String, port: Int, pin: String): String? = try {
        val request = Request.Builder().url("http://${PcBridgeRules.urlHost(ip)}:$port/ping").header(PIN_HEADER, pin.trim()).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.i(TAG, "$ip answered ${response.code}")
                return null
            }
            val body = response.body?.string().orEmpty()
            runCatching { JSONObject(body).optString("host") }.getOrNull()?.ifBlank { ip } ?: ip
        }
    } catch (e: Exception) {
        Log.i(TAG, "$ip: ${e.javaClass.simpleName}: ${e.message}")
        null
    }

    /** The Wi-Fi the phone is connected to (when the active network is Wi-Fi), and its own hotspot(s). */
    private fun phoneNets(context: Context): List<PhoneNet> {
        val nets = mutableListOf<PhoneNet>()
        var activeIface: String? = null
        try {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val network = connectivity?.activeNetwork
            val caps = connectivity?.getNetworkCapabilities(network)
            val link = connectivity?.getLinkProperties(network)
            activeIface = link?.interfaceName
            val onLan = caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                )
            if (link != null && onLan) {
                val v4 = link.linkAddresses.firstOrNull { it.address is Inet4Address }
                // 192.0.0.4 on an IPv6-only network is Android's translator (CLAT), not a real LAN address.
                val realV4 = v4?.takeUnless { it.address.hostAddress?.startsWith("192.0.0.") == true }
                val v6 = link.linkAddresses
                    .filter { it.address is Inet6Address && !it.address.isLinkLocalAddress }
                    .mapNotNull { LaptopFinderRules.ipv6Prefix64(it.address.hostAddress.orEmpty()) }
                    .distinct()
                nets += PhoneNet(link.interfaceName, realV4?.address?.hostAddress, realV4?.prefixLength ?: 0, v6)
            }
        } catch (_: SecurityException) {
            // No network state: the hotspot can still be looked at below.
        }
        nets += PhoneHotspot.interfaces(activeIface).map { h ->
            PhoneNet(h.name, h.ipv4, h.prefix, h.ipv6Prefixes, h.broadcast)
        }
        return nets
    }
}

/** One of the phone's own hotspot (tethering) interfaces. */
class HotspotIface(
    val name: String,
    val ipv4: String,
    val prefix: Int,
    val broadcast: InetAddress?,
    val ipv6Prefixes: List<String>,
)

/**
 * The phone's own hotspot: with it on, the laptop can join the phone's network (the phone's
 * internet comes from mobile data then, not Wi-Fi). Apps can't ask Android about tethering, so
 * it's the interfaces that are up with a private IPv4 address and aren't mobile data, VPN or
 * the network the phone itself is on.
 */
object PhoneHotspot {

    /** Interface names that are never a hotspot: mobile data, tunnels, virtual and loopback. */
    private val NOT_A_HOTSPOT = Regex("^(lo|rmnet|ccmni|ccemni|ccinet|pdp|wwan|v4-|clat|dummy|tun|ppp|ip6|ip_vti|sit|gre|erspan|ifb|bond|teql|p2p)", RegexOption.IGNORE_CASE)

    /** Pure: whether an interface named [name] (up, with a private IPv4) can be the phone's hotspot. */
    fun isHotspotCandidate(name: String, activeIface: String?): Boolean =
        name != activeIface && !NOT_A_HOTSPOT.containsMatchIn(name)

    fun interfaces(activeIface: String?): List<HotspotIface> = try {
        val all = NetworkInterface.getNetworkInterfaces()?.let { java.util.Collections.list(it) }.orEmpty()
        all.mapNotNull { nif ->
            if (!nif.isUp || nif.isLoopback || !isHotspotCandidate(nif.name, activeIface)) return@mapNotNull null
            val v4 = nif.interfaceAddresses.firstOrNull { (it.address as? Inet4Address)?.isSiteLocalAddress == true } ?: return@mapNotNull null
            val v6 = nif.interfaceAddresses
                .mapNotNull { (it.address as? Inet6Address)?.takeUnless { a -> a.isLinkLocalAddress } }
                .mapNotNull { LaptopFinderRules.ipv6Prefix64(it.hostAddress.orEmpty()) }
                .distinct()
            HotspotIface(nif.name, v4.address.hostAddress.orEmpty(), v4.networkPrefixLength.toInt(), v4.broadcast, v6)
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun isOn(activeIface: String?): Boolean = interfaces(activeIface).isNotEmpty()
}

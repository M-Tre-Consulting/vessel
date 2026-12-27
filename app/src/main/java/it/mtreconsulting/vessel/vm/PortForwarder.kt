package it.mtreconsulting.vessel.vm

import android.util.Log
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** AVF has no port forwarding of its own, so this relays phone ports to the guest. */
class PortForwarder(private val address: () -> String?) : AutoCloseable {
    private val servers = mutableMapOf<Int, ServerSocket>()
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private var current = emptyList<Forward>()
    private var lan = false

    /** Can be called while the machine runs. Unchanged forwards keep their connections. */
    @Synchronized fun update(forwards: List<Forward>, lan: Boolean) {
        (if (lan != this.lan) current else current - forwards.toSet()).forEach { servers.remove(it.host)?.close() }
        this.lan = lan; current = forwards
        forwards.filter { it.host !in servers }.forEach { f ->
            runCatching { ServerSocket().apply { reuseAddress = true; bind(if (lan) InetSocketAddress(f.host) else InetSocketAddress(InetAddress.getLoopbackAddress(), f.host)) } }
                .onSuccess { server -> servers[f.host] = server; thread(name = "forward-${f.host}") { accept(server, f.guest) } }
                .onFailure { Log.w(TAG, "Port ${f.host} is not available", it) }
        }
    }

    private fun accept(server: ServerSocket, port: Int) {
        while (!server.isClosed) {
            val client = runCatching { server.accept() }.getOrNull() ?: return
            thread {
                val guest = connect(port, address())
                if (guest == null) client.close() else { clients += client; clients += guest; pump(client, guest); pump(guest, client) }
            }
        }
    }
    private fun pump(from: Socket, to: Socket) = thread {
        runCatching { from.getInputStream().copyTo(to.getOutputStream()) }
        listOf(from, to).forEach { runCatching { it.close() }; clients -= it }
    }

    @Synchronized override fun close() {
        servers.values.forEach { runCatching { it.close() } }; servers.clear(); current = emptyList()
        clients.forEach { runCatching { it.close() } }; clients.clear()
    }

    companion object {
        private const val TAG = "VesselNet"

        /** The guest's address is assigned by the phone. Without our helper in the machine nobody tells us, so look for the port on the VM network. */
        fun connect(port: Int, address: String? = null): Socket? {
            if (address != null) return runCatching { Socket().apply { connect(InetSocketAddress(address, port), 4000) } }.getOrNull()
            val hosts = NetworkInterface.getNetworkInterfaces().toList().filter { it.name.startsWith("avf") || it.name.startsWith("vmtap") }
                .flatMap { it.interfaceAddresses }.filter { it.address.address.size == 4 && it.networkPrefixLength >= 24 }
                .flatMap { a -> (1..254).map { n -> a.address.address.clone().also { it[3] = n.toByte() } }.filter { !it.contentEquals(a.address.address) } }
            if (hosts.isEmpty()) return null
            val pool = Executors.newFixedThreadPool(64)
            return try {
                pool.invokeAny(hosts.map { h -> Callable { Socket().apply { connect(InetSocketAddress(InetAddress.getByAddress(h), port), 700) } } }, 4, TimeUnit.SECONDS)
            } catch (e: Exception) { null } finally { pool.shutdown() }
        }

        /** This phone's address on the local network, to show next to shared ports. */
        fun lanAddress(): String? = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && (it.name.startsWith("wlan") || it.name.startsWith("eth")) }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it.address.size == 4 && it.isSiteLocalAddress }?.hostAddress
    }
}

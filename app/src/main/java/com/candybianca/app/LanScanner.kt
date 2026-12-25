package com.candybianca.app

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Recherche d'une machine Simply-Fi sur le réseau local du téléphone. */
object LanScanner {
    data class Found(val ip: String, val status: MachineStatus, val latencyMs: Long)

    private val MACHINE_FIELDS = setOf("machmd", "pr", "prcode", "prstr", "prph", "statuslavatrice")

    // Interfaces à ignorer : données mobiles, VPN, partage de connexion, interfaces virtuelles.
    private val IGNORED_PREFIXES = listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "p2p", "dummy", "sit", "ip6tnl", "radio", "v4-")

    /** Préfixes IPv4 /24 des interfaces Wi-Fi / Ethernet du téléphone (ex. « 192.168.1 »). */
    fun localSubnetPrefixes(): List<String> {
        val prefixes = LinkedHashSet<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase(Locale.ROOT)
                if (IGNORED_PREFIXES.any { name.startsWith(it) }) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val b = addr.address
                        prefixes.add("${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}")
                    }
                }
            }
        } catch (_: Exception) {
        }
        return prefixes.toList()
    }

    /** Lit http-read.json sur une adresse ; renvoie la machine si la réponse contient ses champs. */
    fun probeHost(ip: String, port: Int, key: String, timeoutMs: Int): Found? {
        return try {
            val r = MachineClient(ip, port, key, timeoutMs).read()
            if (r.fields.keys.none { it.lowercase(Locale.ROOT) in MACHINE_FIELDS }) return null
            val st = Protocol.normalizeStatus(r.fields).copy(online = true, latencyMs = r.latencyMs, rawJson = r.rawJson)
            Found(ip, st, r.latencyMs)
        } catch (_: Exception) {
            null
        }
    }

    private val PREFIX = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")

    /**
     * Scanne les réseaux /24 du téléphone et les préfixes supplémentaires (ex. celui de la passerelle)
     * à la recherche d'une Candy Simply-Fi.
     */
    fun findMachine(
        key: String,
        port: Int = 80,
        timeoutMs: Int = 700,
        threads: Int = 24,
        extraPrefixes: List<String> = emptyList(),
    ): List<Found> {
        val prefixes = LinkedHashSet<String>()
        for (p in extraPrefixes) if (PREFIX.matches(p)) prefixes.add(p)
        prefixes.addAll(localSubnetPrefixes())
        val hosts = ArrayList<String>()
        for (prefix in prefixes) {
            for (i in 1..254) hosts.add("$prefix.$i")
        }
        if (hosts.isEmpty()) return emptyList()
        return scanHosts(hosts, port, key, timeoutMs, threads)
    }

    private fun scanHosts(hosts: List<String>, port: Int, key: String, timeoutMs: Int, threads: Int): List<Found> {
        val found = java.util.Collections.synchronizedList(ArrayList<Found>())
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val tasks = hosts.map { ip ->
                Callable {
                    probeHost(ip, port, key, timeoutMs)?.let { found.add(it) }
                    null
                }
            }
            pool.invokeAll(tasks)
        } catch (_: Exception) {
        } finally {
            pool.shutdownNow()
        }
        return found.toList()
    }
}

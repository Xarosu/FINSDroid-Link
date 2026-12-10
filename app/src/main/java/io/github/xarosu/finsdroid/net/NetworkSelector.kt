/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.xarosu.finsdroid.data.NetworkPreference
import java.net.Inet4Address

/**
 * Elige la red de Android por la que hablar con el PLC.
 *
 * Con un adaptador USB-Ethernet y Wi-Fi a la vez, Android manda el tráfico por
 * la red por defecto (normalmente la Wi-Fi). Asociando el socket a la red
 * Ethernet con [Network.bindSocket] las tramas salen por el cable.
 *
 * Ojo: muchos móviles solo admiten DHCP en Ethernet (no dejan poner IP fija).
 * Conectados directamente a un PLC, que no da DHCP, el adaptador queda sin IPv4.
 * Por eso en modo AUTO solo se usa Ethernet si tiene IPv4.
 */
class NetworkSelector(context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    /**
     * Red elegida. [localIp] es null si la red no tiene IPv4 (típico de un
     * adaptador Ethernet sin DHCP en un móvil que no permite IP fija).
     */
    data class Choice(val network: Network?, val label: String, val localIp: String?)

    /** Devuelve la red elegida, o null si se pidió Ethernet/Wi-Fi y no está disponible. */
    fun select(preference: NetworkPreference): Choice? {
        val ethernet = find(NetworkCapabilities.TRANSPORT_ETHERNET)
        val ethernetHasIp = ethernet?.let { localIpv4(it) } != null
        val wifi = find(NetworkCapabilities.TRANSPORT_WIFI)
        val network = when (preference) {
            NetworkPreference.ETHERNET -> ethernet ?: return null
            NetworkPreference.WIFI -> wifi ?: return null
            // Ethernet solo si tiene IPv4; si no, la red por defecto (normalmente Wi-Fi).
            NetworkPreference.AUTO -> if (ethernetHasIp) ethernet else cm.activeNetwork
        }
        return Choice(network, labelOf(network), network?.let { localIpv4(it) })
    }

    @Suppress("DEPRECATION") // allNetworks sigue siendo la forma sencilla de listar redes
    private fun find(transport: Int): Network? =
        cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(transport) == true }

    private fun labelOf(network: Network?): String {
        val caps = network?.let { cm.getNetworkCapabilities(it) } ?: return "default"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
            else -> "Other"
        }
    }

    private fun localIpv4(network: Network): String? =
        cm.getLinkProperties(network)?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress

    companion object {
        /** Último número de una IPv4 ("192.168.250.1" → 1). Es el nodo FINS por defecto. */
        fun lastOctet(ip: String?): Int? =
            ip?.trim()?.split('.')?.takeIf { it.size == 4 }?.last()?.toIntOrNull()?.takeIf { it in 1..254 }
    }
}

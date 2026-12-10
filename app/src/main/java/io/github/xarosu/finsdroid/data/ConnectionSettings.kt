/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.data

import android.content.Context

enum class ConnectionMode { SIMULATOR, TCP, UDP }

/** Red de Android por la que se abre el socket. */
enum class NetworkPreference { AUTO, ETHERNET, WIFI }

data class ConnectionSettings(
    val mode: ConnectionMode = ConnectionMode.SIMULATOR,
    val host: String = "192.168.250.1",
    val port: Int = 9600,
    /** Nodo FINS del PLC (solo UDP). null = último número de la IP del PLC. */
    val plcNode: Int? = null,
    /** Nodo FINS de este dispositivo. TCP: 0/null = lo asigna el PLC. UDP: null = último número de la IP local. */
    val clientNode: Int? = null,
    val network: NetworkPreference = NetworkPreference.AUTO,
    val timeoutMs: Int = 2000,
    val pollMs: Long = 500,
)

/** Guarda los ajustes en SharedPreferences. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): ConnectionSettings {
        val d = ConnectionSettings()
        return ConnectionSettings(
            mode = enumOr(prefs.getString(K_MODE, null), d.mode),
            host = prefs.getString(K_HOST, d.host) ?: d.host,
            port = prefs.getInt(K_PORT, d.port),
            plcNode = prefs.getInt(K_PLC_NODE, -1).takeIf { it >= 0 },
            clientNode = prefs.getInt(K_CLIENT_NODE, -1).takeIf { it >= 0 },
            network = enumOr(prefs.getString(K_NETWORK, null), d.network),
            timeoutMs = prefs.getInt(K_TIMEOUT, d.timeoutMs),
            pollMs = prefs.getLong(K_POLL, d.pollMs),
        )
    }

    fun save(s: ConnectionSettings) {
        prefs.edit()
            .putString(K_MODE, s.mode.name)
            .putString(K_HOST, s.host)
            .putInt(K_PORT, s.port)
            .putInt(K_PLC_NODE, s.plcNode ?: -1)
            .putInt(K_CLIENT_NODE, s.clientNode ?: -1)
            .putString(K_NETWORK, s.network.name)
            .putInt(K_TIMEOUT, s.timeoutMs)
            .putLong(K_POLL, s.pollMs)
            .apply()
    }

    fun loadWatchList(): List<String> =
        prefs.getString(K_WATCH, null)?.split(',')?.filter { it.isNotBlank() } ?: listOf("D0", "W0.00", "D100")

    fun saveWatchList(addresses: List<String>) {
        prefs.edit().putString(K_WATCH, addresses.joinToString(",")).apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private companion object {
        const val K_MODE = "mode"
        const val K_HOST = "host"
        const val K_PORT = "port"
        const val K_PLC_NODE = "plcNode"
        const val K_CLIENT_NODE = "clientNode"
        const val K_NETWORK = "network"
        const val K_TIMEOUT = "timeoutMs"
        const val K_POLL = "pollMs"
        const val K_WATCH = "watch"
    }
}

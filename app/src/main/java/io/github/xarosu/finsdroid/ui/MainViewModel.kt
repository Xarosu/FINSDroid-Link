/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.xarosu.finsdroid.R
import io.github.xarosu.finsdroid.data.ConnectionMode
import io.github.xarosu.finsdroid.data.ConnectionSettings
import io.github.xarosu.finsdroid.data.NetworkPreference
import io.github.xarosu.finsdroid.data.SettingsStore
import io.github.xarosu.finsdroid.fins.FinsAddress
import io.github.xarosu.finsdroid.fins.FinsClient
import io.github.xarosu.finsdroid.fins.FinsEndCodeException
import io.github.xarosu.finsdroid.fins.FinsException
import io.github.xarosu.finsdroid.fins.FinsFrame
import io.github.xarosu.finsdroid.fins.FinsFrameListener
import io.github.xarosu.finsdroid.fins.FinsSimulatorTransport
import io.github.xarosu.finsdroid.fins.FinsSocketOptions
import io.github.xarosu.finsdroid.fins.FinsTcpTransport
import io.github.xarosu.finsdroid.fins.FinsTransport
import io.github.xarosu.finsdroid.fins.FinsUdpTransport
import io.github.xarosu.finsdroid.net.NetworkSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramSocket
import java.net.Socket

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data class Connected(val summary: String) : ConnectionState
    data class Failed(val message: String) : ConnectionState
}

data class FrameLogEntry(val id: Long, val timeMs: Long, val sent: Boolean, val hex: String)

data class WatchItem(
    val id: Long,
    val address: FinsAddress,
    val word: Int? = null,
    val bit: Boolean? = null,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val networks = NetworkSelector(app)

    private var client: FinsClient? = null
    private var pollJob: Job? = null
    private var nextId = 1L

    var settings: ConnectionSettings = store.load()
        private set

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _plcInfo = MutableStateFlow<String?>(null)
    val plcInfo: StateFlow<String?> = _plcInfo.asStateFlow()

    private val _readResult = MutableStateFlow<List<Pair<FinsAddress, Int>>>(emptyList())
    val readResult: StateFlow<List<Pair<FinsAddress, Int>>> = _readResult.asStateFlow()

    private val _format = MutableStateFlow(ValueFormat.UNSIGNED)
    val format: StateFlow<ValueFormat> = _format.asStateFlow()

    private val _watch = MutableStateFlow(store.loadWatchList().mapNotNull { FinsAddress.parse(it) }.map { WatchItem(nextId++, it) })
    val watch: StateFlow<List<WatchItem>> = _watch.asStateFlow()

    private val _polling = MutableStateFlow(false)
    val polling: StateFlow<Boolean> = _polling.asStateFlow()

    private val _frames = MutableStateFlow<List<FrameLogEntry>>(emptyList())
    val frames: StateFlow<List<FrameLogEntry>> = _frames.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** Mensajes cortos para mostrar en un Snackbar. */
    val messages = _messages.receiveAsFlow()

    private val frameListener = FinsFrameListener { sent, frame ->
        val entry = FrameLogEntry(System.nanoTime(), System.currentTimeMillis(), sent, FinsFrame.toHex(frame))
        _frames.update { (it + entry).takeLast(MAX_FRAMES) }
    }

    private fun str(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    private fun message(text: String) {
        _messages.trySend(text)
    }

    // ---- Conexión ----

    fun saveSettings(s: ConnectionSettings) {
        settings = s
        store.save(s)
    }

    fun connect(s: ConnectionSettings) {
        if (_state.value is ConnectionState.Connecting) return
        saveSettings(s)
        disconnect()
        _state.value = ConnectionState.Connecting
        viewModelScope.launch {
            var c: FinsClient? = null
            try {
                val (transport, route) = createTransport(s)
                c = FinsClient(transport, frameListener)
                c.open()
                // UDP no tiene conexión: hasta que el PLC responde no sabemos si está ahí.
                // Cualquier respuesta FINS (aunque sea un código de error) confirma que hay PLC.
                val info = try {
                    c.readControllerInfo().let { "${it.model} ${it.version}".trim() }
                } catch (e: FinsEndCodeException) {
                    null
                }
                client = c
                _plcInfo.value = info
                val nodes = c.nodes
                _state.value = ConnectionState.Connected(
                    str(R.string.connected_summary, s.mode.name, route, nodes.da1, nodes.sa1)
                )
                refreshPlcInfo()
            } catch (e: CancellationException) {
                c?.close(); throw e
            } catch (e: Exception) {
                c?.close()
                _state.value = ConnectionState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun createTransport(s: ConnectionSettings): Pair<FinsTransport, String> {
        if (s.mode == ConnectionMode.SIMULATOR) return FinsSimulatorTransport() to str(R.string.route_simulator)
        val choice = networks.select(s.network)
            ?: throw FinsException(
                str(if (s.network == NetworkPreference.ETHERNET) R.string.error_no_ethernet else R.string.error_no_wifi)
            )
        if (s.network == NetworkPreference.ETHERNET && choice.localIp == null) {
            throw FinsException(str(R.string.error_ethernet_no_ip))
        }
        val net = choice.network
        val options = FinsSocketOptions(
            host = s.host.trim(),
            port = s.port,
            timeoutMs = s.timeoutMs,
            bindSocket = net?.let { n -> { sock: Socket -> n.bindSocket(sock) } },
            bindDatagramSocket = net?.let { n -> { sock: DatagramSocket -> n.bindSocket(sock) } },
        )
        val route = choice.label + (choice.localIp?.let { " $it" } ?: "")
        val transport = when (s.mode) {
            ConnectionMode.TCP -> FinsTcpTransport(options, s.clientNode ?: 0)
            else -> FinsUdpTransport(
                options,
                plcNode = s.plcNode ?: NetworkSelector.lastOctet(s.host) ?: 1,
                clientNode = s.clientNode ?: NetworkSelector.lastOctet(choice.localIp) ?: DEFAULT_UDP_CLIENT_NODE,
            )
        }
        return transport to route
    }

    fun disconnect() {
        stopPolling()
        client?.close()
        client = null
        _plcInfo.value = null
        if (_state.value !is ConnectionState.Connecting) _state.value = ConnectionState.Disconnected
    }

    /** Lee modo y reloj del PLC (cada comando es opcional: no todos los PLC los admiten). */
    fun refreshPlcInfo() {
        val c = client ?: return
        viewModelScope.launch {
            val parts = mutableListOf<String>()
            _plcInfo.value?.let { parts += it }
            runCatching { c.readStatus() }.getOrNull()?.let {
                parts += str(R.string.plc_mode, it.mode.name) +
                    (if (it.fatalError) " · FATAL" else "") + (if (it.nonFatalError) " · ERR" else "")
            }
            runCatching { c.readClock() }.getOrNull()?.let { parts += it }
            _plcInfo.value = parts.distinct().joinToString("\n").ifBlank { null }
        }
    }

    // ---- Lectura y escritura ----

    fun setFormat(f: ValueFormat) {
        _format.value = f
    }

    fun read(addressText: String, countText: String) {
        val c = requireClient() ?: return
        val address = FinsAddress.parse(addressText) ?: return message(str(R.string.error_address, addressText))
        viewModelScope.launch {
            runOperation {
                if (address.isBit) {
                    val v = c.readBit(address)
                    _readResult.value = listOf(address to if (v) 1 else 0)
                } else {
                    val count = countText.toIntOrNull()?.coerceIn(1, FinsClient.MAX_WORDS_TOTAL) ?: 1
                    val words = c.readWords(address, count)
                    _readResult.value = words.mapIndexed { i, w -> address.copy(word = address.word + i) to w }
                }
            }
        }
    }

    fun write(addressText: String, valueText: String) {
        if (requireClient() == null) return
        viewModelScope.launch { doWrite(addressText, valueText) }
    }

    /** Escribe una palabra (o varias separadas por comas) o un bit. */
    private suspend fun doWrite(addressText: String, valueText: String) {
        val c = client ?: return
        val address = FinsAddress.parse(addressText) ?: return message(str(R.string.error_address, addressText))
        runOperation {
            if (address.isBit) {
                val v = ValueFormat.parseBit(valueText) ?: return@runOperation message(str(R.string.error_value, valueText))
                c.writeBit(address, v)
            } else {
                val values = valueText.split(',', ';').map { ValueFormat.parseWord(it) }
                if (values.any { it == null }) return@runOperation message(str(R.string.error_value, valueText))
                c.writeWords(address, values.map { it!! }.toIntArray())
            }
            message(str(R.string.written, address.toString()))
        }
    }

    // ---- Monitorización ----

    fun addWatch(addressText: String): Boolean {
        val address = FinsAddress.parse(addressText) ?: run { message(str(R.string.error_address, addressText)); return false }
        _watch.update { it + WatchItem(nextId++, address) }
        persistWatch()
        if (client != null && !_polling.value) pollOnce()
        return true
    }

    fun removeWatch(id: Long) {
        _watch.update { list -> list.filterNot { it.id == id } }
        persistWatch()
    }

    /** Pulsar en un bit lo invierte; en una palabra se escribe el valor indicado. */
    fun toggleBit(item: WatchItem) {
        val c = requireClient() ?: return
        val current = item.bit ?: return
        viewModelScope.launch {
            runOperation { c.writeBit(item.address, !current) }
            pollCycle()
        }
    }

    fun writeWatch(item: WatchItem, valueText: String) {
        if (requireClient() == null) return
        viewModelScope.launch {
            doWrite(item.address.toString(), valueText)
            pollCycle()
        }
    }

    fun setPolling(enabled: Boolean) {
        if (enabled) startPolling() else stopPolling()
    }

    private fun startPolling() {
        if (pollJob?.isActive == true || requireClient() == null) return
        _polling.value = true
        pollJob = viewModelScope.launch {
            while (isActive) {
                if (!pollCycle()) break
                delay(settings.pollMs.coerceAtLeast(MIN_POLL_MS))
            }
            _polling.value = false
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
        _polling.value = false
    }

    private fun pollOnce() {
        if (client == null) return
        viewModelScope.launch { pollCycle() }
    }

    /** Lee todas las direcciones vigiladas. Devuelve false si se perdió la conexión. */
    private suspend fun pollCycle(): Boolean {
        val c = client ?: return false
        for (item in _watch.value) {
            val updated = try {
                if (item.address.isBit) item.copy(bit = c.readBit(item.address), error = null)
                else item.copy(word = c.readWords(item.address, 1)[0], error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FinsEndCodeException) {
                item.copy(error = "0x%04X".format(e.endCode))
            } catch (e: Exception) {
                handleConnectionError(e)
                return false
            }
            _watch.update { list -> list.map { if (it.id == item.id) updated else it } }
        }
        return true
    }

    private fun persistWatch() = store.saveWatchList(_watch.value.map { it.address.toString() })

    // ---- Registro de tramas ----

    fun clearFrames() {
        _frames.value = emptyList()
    }

    // ---- Utilidades ----

    private fun requireClient(): FinsClient? = client ?: run { message(str(R.string.error_not_connected)); null }

    private suspend fun runOperation(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FinsEndCodeException) {
            message(e.message ?: "FINS error")
        } catch (e: IllegalArgumentException) {
            message(e.message ?: "Invalid argument")
        } catch (e: Exception) {
            handleConnectionError(e)
        }
    }

    /** Error de red: si el transporte se cerró (TCP), la conexión ha terminado. */
    private fun handleConnectionError(e: Exception) {
        val text = e.message ?: e.javaClass.simpleName
        if (client?.isOpen == false) {
            stopPolling()
            client = null
            _plcInfo.value = null
            _state.value = ConnectionState.Failed(text)
        } else {
            message(text)
        }
    }

    override fun onCleared() {
        client?.close()
    }

    private companion object {
        const val MAX_FRAMES = 300
        const val MIN_POLL_MS = 100L
        const val DEFAULT_UDP_CLIENT_NODE = 2
    }
}

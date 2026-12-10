/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.xarosu.finsdroid.R
import io.github.xarosu.finsdroid.data.ConnectionMode
import io.github.xarosu.finsdroid.data.ConnectionSettings
import io.github.xarosu.finsdroid.data.NetworkPreference
import io.github.xarosu.finsdroid.databinding.FragmentConnectionBinding
import kotlinx.coroutines.launch

class ConnectionFragment : Fragment() {

    private var _binding: FragmentConnectionBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentConnectionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (savedInstanceState == null) fill(viewModel.settings)
        updateModeViews(selectedMode())

        binding.modeGroup.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) updateModeViews(selectedMode())
        }
        binding.connectButton.setOnClickListener {
            when (viewModel.state.value) {
                is ConnectionState.Connected, ConnectionState.Connecting -> viewModel.disconnect()
                else -> readSettings(validate = true)?.let { viewModel.connect(it) }
            }
        }
        binding.refreshInfoButton.setOnClickListener { viewModel.refreshPlcInfo() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect { render(it) } }
                launch {
                    viewModel.plcInfo.collect { info ->
                        binding.plcInfo.isVisible = info != null
                        binding.plcInfo.text = info
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        readSettings(validate = false)?.let { viewModel.saveSettings(it) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun render(state: ConnectionState) {
        val ctx = requireContext()
        val (title, detail, color) = when (state) {
            ConnectionState.Disconnected -> Triple(getString(R.string.status_disconnected), "", null)
            ConnectionState.Connecting -> Triple(getString(R.string.status_connecting), "", null)
            is ConnectionState.Connected -> Triple(getString(R.string.status_connected), state.summary, R.color.status_ok)
            is ConnectionState.Failed -> Triple(getString(R.string.status_failed), state.message, R.color.status_error)
        }
        binding.statusText.text = title
        if (color != null) binding.statusText.setTextColor(ContextCompat.getColor(ctx, color))
        else binding.statusText.setTextColor(binding.statusDetail.currentTextColor)
        binding.statusDetail.text = detail
        binding.statusDetail.isVisible = detail.isNotEmpty()

        val busy = state is ConnectionState.Connected || state is ConnectionState.Connecting
        binding.connectButton.setText(if (busy) R.string.disconnect else R.string.connect)
        binding.refreshInfoButton.isEnabled = state is ConnectionState.Connected
        listOf(
            binding.modeGroup, binding.hostInput, binding.portInput, binding.plcNodeInput,
            binding.clientNodeInput, binding.networkGroup, binding.timeoutInput,
        ).forEach { it.isEnabled = !busy }
        listOf(binding.modeSimulator, binding.modeTcp, binding.modeUdp, binding.netAuto, binding.netEthernet, binding.netWifi)
            .forEach { it.isEnabled = !busy }
    }

    private fun selectedMode(): ConnectionMode = when (binding.modeGroup.checkedButtonId) {
        R.id.modeTcp -> ConnectionMode.TCP
        R.id.modeUdp -> ConnectionMode.UDP
        else -> ConnectionMode.SIMULATOR
    }

    private fun updateModeViews(mode: ConnectionMode) {
        binding.networkSettings.isVisible = mode != ConnectionMode.SIMULATOR
        binding.simulatorHelp.isVisible = mode == ConnectionMode.SIMULATOR
        binding.plcNodeLayout.isVisible = mode == ConnectionMode.UDP
        binding.nodeHelp.setText(if (mode == ConnectionMode.TCP) R.string.node_help_tcp else R.string.node_help_udp)
    }

    private fun fill(s: ConnectionSettings) {
        binding.modeGroup.check(
            when (s.mode) {
                ConnectionMode.SIMULATOR -> R.id.modeSimulator
                ConnectionMode.TCP -> R.id.modeTcp
                ConnectionMode.UDP -> R.id.modeUdp
            }
        )
        binding.networkGroup.check(
            when (s.network) {
                NetworkPreference.AUTO -> R.id.netAuto
                NetworkPreference.ETHERNET -> R.id.netEthernet
                NetworkPreference.WIFI -> R.id.netWifi
            }
        )
        binding.hostInput.setText(s.host)
        binding.portInput.setText(s.port.toString())
        binding.plcNodeInput.setText(s.plcNode?.toString() ?: "")
        binding.clientNodeInput.setText(s.clientNode?.toString() ?: "")
        binding.timeoutInput.setText(s.timeoutMs.toString())
        binding.pollInput.setText(s.pollMs.toString())
    }

    /** Lee el formulario. Con [validate] marca los errores y devuelve null si hay alguno. */
    private fun readSettings(validate: Boolean): ConnectionSettings? {
        val mode = selectedMode()
        val host = binding.hostInput.text?.toString()?.trim().orEmpty()
        val port = binding.portInput.text?.toString()?.toIntOrNull()
        val hostOk = isIpv4(host)
        val portOk = port != null && port in 1..65535
        if (validate) {
            val needsNetwork = mode != ConnectionMode.SIMULATOR
            binding.hostLayout.error = if (needsNetwork && !hostOk) getString(R.string.error_host) else null
            binding.portLayout.error = if (needsNetwork && !portOk) getString(R.string.error_port) else null
            if (needsNetwork && (!hostOk || !portOk)) return null
        }
        val d = ConnectionSettings()
        return ConnectionSettings(
            mode = mode,
            host = host.ifEmpty { d.host },
            port = if (portOk) port!! else d.port,
            plcNode = binding.plcNodeInput.text?.toString()?.toIntOrNull()?.takeIf { it in 0..254 },
            clientNode = binding.clientNodeInput.text?.toString()?.toIntOrNull()?.takeIf { it in 0..254 },
            network = when (binding.networkGroup.checkedButtonId) {
                R.id.netEthernet -> NetworkPreference.ETHERNET
                R.id.netWifi -> NetworkPreference.WIFI
                else -> NetworkPreference.AUTO
            },
            timeoutMs = binding.timeoutInput.text?.toString()?.toIntOrNull()?.coerceIn(200, 30_000) ?: d.timeoutMs,
            pollMs = binding.pollInput.text?.toString()?.toLongOrNull()?.coerceIn(100, 60_000) ?: d.pollMs,
        )
    }

    private fun isIpv4(text: String): Boolean {
        val parts = text.split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && (p.toIntOrNull() ?: -1) in 0..255 }
    }
}

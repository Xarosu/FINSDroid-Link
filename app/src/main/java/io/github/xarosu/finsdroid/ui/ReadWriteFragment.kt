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
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.xarosu.finsdroid.R
import io.github.xarosu.finsdroid.databinding.FragmentReadWriteBinding
import io.github.xarosu.finsdroid.fins.FinsAddress
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ReadWriteFragment : Fragment() {

    private var _binding: FragmentReadWriteBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    private val formatButtons = mapOf(
        R.id.fmtUnsigned to ValueFormat.UNSIGNED,
        R.id.fmtSigned to ValueFormat.SIGNED,
        R.id.fmtHex to ValueFormat.HEX,
        R.id.fmtBinary to ValueFormat.BINARY,
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentReadWriteBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            binding.readAddress.setText("D0")
            binding.readCount.setText("10")
            binding.writeAddress.setText("D100")
        }
        val current = viewModel.format.value
        binding.formatGroup.check(formatButtons.entries.first { it.value == current }.key)
        binding.formatGroup.addOnButtonCheckedListener { _, id, isChecked ->
            if (isChecked) formatButtons[id]?.let { viewModel.setFormat(it) }
        }

        binding.readButton.setOnClickListener {
            viewModel.read(binding.readAddress.text.toString(), binding.readCount.text.toString())
        }
        binding.writeButton.setOnClickListener {
            viewModel.write(binding.writeAddress.text.toString(), binding.writeValue.text.toString())
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.readResult, viewModel.format) { rows, fmt -> render(rows, fmt) }
                    .collect { binding.readResult.text = it }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun render(rows: List<Pair<FinsAddress, Int>>, fmt: ValueFormat): String {
        if (rows.isEmpty()) return getString(R.string.no_data)
        val width = rows.maxOf { it.first.toString().length }
        return rows.joinToString("\n") { (address, value) ->
            val shown = if (address.isBit) value.toString() else fmt.format(value)
            address.toString().padEnd(width) + "  " + shown
        }
    }
}

/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.ui

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.xarosu.finsdroid.R
import io.github.xarosu.finsdroid.databinding.FragmentMonitorBinding
import io.github.xarosu.finsdroid.databinding.ItemWatchBinding
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MonitorFragment : Fragment() {

    private var _binding: FragmentMonitorBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()
    private var format = ValueFormat.UNSIGNED
    private var updatingSwitch = false

    private val adapter = WatchAdapter(
        onClick = { item -> if (item.address.isBit) viewModel.toggleBit(item) else askValue(item) },
        onDelete = { item -> viewModel.removeWatch(item.id) },
        formatValue = { item -> describe(item) },
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMonitorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.watchList.layoutManager = LinearLayoutManager(requireContext())
        binding.watchList.adapter = adapter

        binding.addWatchButton.setOnClickListener { addWatch() }
        binding.watchAddress.setOnEditorActionListener { _, actionId, _ ->
            (actionId == EditorInfo.IME_ACTION_DONE).also { if (it) addWatch() }
        }
        binding.pollSwitch.setOnCheckedChangeListener { _, checked ->
            if (!updatingSwitch) viewModel.setPolling(checked)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(viewModel.watch, viewModel.format) { list, fmt -> list to fmt }.collect { (list, fmt) ->
                        val changedFormat = fmt != format
                        format = fmt
                        adapter.submitList(list)
                        if (changedFormat) adapter.notifyItemRangeChanged(0, list.size)
                    }
                }
                launch {
                    viewModel.polling.collect {
                        updatingSwitch = true
                        binding.pollSwitch.isChecked = it
                        updatingSwitch = false
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.watchList.adapter = null
        _binding = null
    }

    private fun addWatch() {
        val text = binding.watchAddress.text?.toString().orEmpty()
        if (text.isNotBlank() && viewModel.addWatch(text)) binding.watchAddress.setText("")
    }

    private fun describe(item: WatchItem): String = when {
        item.error != null -> "ERR ${item.error}"
        item.bit != null -> if (item.bit) "1  ON" else "0  off"
        item.word != null -> format.format(item.word)
        else -> "—"
    }

    private fun askValue(item: WatchItem) {
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(item.word?.let { ValueFormat.UNSIGNED.format(it) } ?: "")
            selectAll()
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(requireContext()).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.write_dialog_title, item.address.toString()))
            .setView(box)
            .setPositiveButton(R.string.write) { _, _ -> viewModel.writeWatch(item, input.text.toString()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}

private class WatchAdapter(
    private val onClick: (WatchItem) -> Unit,
    private val onDelete: (WatchItem) -> Unit,
    private val formatValue: (WatchItem) -> String,
) : ListAdapter<WatchItem, WatchAdapter.Holder>(DIFF) {

    class Holder(val binding: ItemWatchBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemWatchBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val b = holder.binding
        b.watchAddressText.text = item.address.toString()
        b.watchValueText.text = formatValue(item)
        if (item.error != null) {
            b.watchValueText.setTextColor(ContextCompat.getColor(b.root.context, R.color.status_error))
        } else {
            b.watchValueText.setTextColor(b.watchAddressText.currentTextColor)
        }
        b.root.setOnClickListener { onClick(item) }
        b.watchDelete.setOnClickListener { onDelete(item) }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<WatchItem>() {
            override fun areItemsTheSame(a: WatchItem, b: WatchItem) = a.id == b.id
            override fun areContentsTheSame(a: WatchItem, b: WatchItem) = a == b
        }
    }
}

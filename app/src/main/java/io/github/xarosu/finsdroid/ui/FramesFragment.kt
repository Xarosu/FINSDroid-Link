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
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.xarosu.finsdroid.R
import io.github.xarosu.finsdroid.databinding.FragmentFramesBinding
import io.github.xarosu.finsdroid.databinding.ItemFrameBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro de las tramas FINS enviadas (→) y recibidas (←), en hexadecimal. */
class FramesFragment : Fragment() {

    private var _binding: FragmentFramesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()
    private val adapter = FrameAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFramesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val layoutManager = LinearLayoutManager(requireContext())
        binding.frameList.layoutManager = layoutManager
        binding.frameList.adapter = adapter
        binding.clearFramesButton.setOnClickListener { viewModel.clearFrames() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.frames.collect { frames ->
                    // Solo se baja al final si el usuario ya estaba viendo las últimas tramas.
                    val atEnd = layoutManager.findLastVisibleItemPosition() >= adapter.itemCount - 2
                    binding.frameCount.text = getString(R.string.frame_count, frames.size)
                    adapter.submitList(frames) {
                        if (atEnd && frames.isNotEmpty()) binding.frameList.scrollToPosition(frames.size - 1)
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.frameList.adapter = null
        _binding = null
    }
}

private class FrameAdapter : ListAdapter<FrameLogEntry, FrameAdapter.Holder>(DIFF) {

    class Holder(val binding: ItemFrameBinding) : RecyclerView.ViewHolder(binding.root)

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemFrameBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val e = getItem(position)
        val arrow = if (e.sent) "→" else "←"
        holder.binding.frameText.text = "${timeFormat.format(Date(e.timeMs))} $arrow ${e.hex}"
        val color = if (e.sent) R.color.sent else R.color.received
        holder.binding.frameText.setTextColor(ContextCompat.getColor(holder.binding.root.context, color))
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<FrameLogEntry>() {
            override fun areItemsTheSame(a: FrameLogEntry, b: FrameLogEntry) = a.id == b.id
            override fun areContentsTheSame(a: FrameLogEntry, b: FrameLogEntry) = a == b
        }
    }
}

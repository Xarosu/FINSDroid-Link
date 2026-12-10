/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.ui

import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import io.github.xarosu.finsdroid.R
import io.github.xarosu.finsdroid.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

/** Actividad única: cuatro pestañas en la barra inferior. */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val tabs = linkedMapOf(
        R.id.nav_connection to "connection",
        R.id.nav_read_write to "read_write",
        R.id.nav_monitor to "monitor",
        R.id.nav_frames to "frames",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        if (savedInstanceState == null) {
            showTab(R.id.nav_connection)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.messages.collect { text ->
                    Snackbar.make(binding.root, text, Snackbar.LENGTH_LONG)
                        .setAnchorView(binding.bottomNav)
                        .show()
                }
            }
        }
    }

    /**
     * Muestra una pestaña. Los fragments se crean una vez y luego solo se
     * ocultan/muestran, para conservar lo escrito en cada pantalla.
     */
    private fun showTab(itemId: Int) {
        val tag = tabs[itemId] ?: return
        val fm = supportFragmentManager
        val tx = fm.beginTransaction().setReorderingAllowed(true)
        tabs.values.forEach { t -> fm.findFragmentByTag(t)?.let { if (t != tag) tx.hide(it) } }
        val existing = fm.findFragmentByTag(tag)
        if (existing == null) tx.add(R.id.container, createFragment(itemId), tag) else tx.show(existing)
        tx.commit()
    }

    private fun createFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_read_write -> ReadWriteFragment()
        R.id.nav_monitor -> MonitorFragment()
        R.id.nav_frames -> FramesFragment()
        else -> ConnectionFragment()
    }
}

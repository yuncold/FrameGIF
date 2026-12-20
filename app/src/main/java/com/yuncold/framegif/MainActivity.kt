// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yuncold.framegif.ui.FrameGifApp
import com.yuncold.framegif.ui.Page
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    private val navigation = Channel<Page>(Channel.CONFLATED)
    private val destinations = navigation.receiveAsFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) handleNotification(intent)
        setContent { FrameGifApp(window, destinations) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotification(intent)
    }

    private fun handleNotification(intent: Intent) {
        when (intent.getStringExtra("com.yuncold.framegif.OPEN_TAB")) {
            "queue" -> navigation.trySend(Page.Tasks)
            "history" -> navigation.trySend(Page.History)
        }
    }
}

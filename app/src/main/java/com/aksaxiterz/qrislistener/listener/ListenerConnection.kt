package com.aksaxiterz.qrislistener.listener

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local state: a previously connected listener is never assumed connected after a restart. */
object ListenerConnection {
    private val state = MutableStateFlow(false)
    val connected = state.asStateFlow()

    fun update(connected: Boolean) {
        state.value = connected
    }
}

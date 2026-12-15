package com.am24.packmybag.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class SoundEffectsSettings(
    savedValue: Boolean?,
    private val save: (Boolean) -> Unit,
) {
    private val enabledState = MutableStateFlow(savedValue ?: true)
    val enabled = enabledState.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        if (enabledState.value == enabled) return
        enabledState.value = enabled
        save(enabled)
    }
}

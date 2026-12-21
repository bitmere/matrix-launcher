package com.matrix.launcher

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Monotonic revision of the shared-preferences state observed by [MatrixSettingsState]. */
internal data class MatrixSettingsSnapshot(val revision: Long)

/**
 * Exposes a [StateFlow] that bumps its [MatrixSettingsSnapshot.revision] whenever any
 * SharedPreferences value changes, so Compose can re-read settings without polling.
 */
internal class MatrixSettingsState(private val prefs: SharedPreferences) {
    private val _snapshot = MutableStateFlow(MatrixSettingsSnapshot(0))
    val snapshot: StateFlow<MatrixSettingsSnapshot> = _snapshot.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _snapshot.update { MatrixSettingsSnapshot(it.revision + 1) }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun refresh() {
        _snapshot.update { MatrixSettingsSnapshot(it.revision + 1) }
    }

    fun unregister() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }
}

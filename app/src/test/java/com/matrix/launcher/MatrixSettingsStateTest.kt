package com.matrix.launcher

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class MatrixSettingsStateTest {
    @Test fun preferenceChangesAndManualRefreshBumpRevision() {
        val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()
        val backing = mutableMapOf<String, Any>()
        val base = mapBackedPrefs(backing)
        lateinit var observablePrefs: SharedPreferences
        observablePrefs = java.lang.reflect.Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)
        ) { _, _, _ -> null }.let {
            java.lang.reflect.Proxy.newProxyInstance(
                SharedPreferences::class.java.classLoader,
                arrayOf(SharedPreferences::class.java)
            ) { _, method, args ->
                when (method.name) {
                    "registerOnSharedPreferenceChangeListener" -> {
                        listeners += args[0] as SharedPreferences.OnSharedPreferenceChangeListener
                        null
                    }
                    "unregisterOnSharedPreferenceChangeListener" -> {
                        listeners -= args[0] as SharedPreferences.OnSharedPreferenceChangeListener
                        null
                    }
                    "edit" -> {
                        val delegate = base.edit()
                        val changed = mutableListOf<String>()
                        lateinit var editorProxy: SharedPreferences.Editor
                        editorProxy = java.lang.reflect.Proxy.newProxyInstance(
                            SharedPreferences.Editor::class.java.classLoader,
                            arrayOf(SharedPreferences.Editor::class.java)
                        ) { _, edMethod, edArgs ->
                            when (edMethod.name) {
                                "putString", "putStringSet", "putInt", "putLong", "putFloat", "putBoolean", "remove" -> {
                                    changed += edArgs[0] as String
                                    edMethod.invoke(delegate, *edArgs)
                                    editorProxy
                                }
                                "apply", "commit" -> {
                                    val res = edMethod.invoke(delegate, *(edArgs ?: emptyArray()))
                                    changed.forEach { key ->
                                        listeners.toList().forEach { it.onSharedPreferenceChanged(observablePrefs, key) }
                                    }
                                    res
                                }
                                else -> edMethod.invoke(delegate, *(edArgs ?: emptyArray()))
                            }
                        } as SharedPreferences.Editor
                        editorProxy
                    }
                    else -> method.invoke(base, *(args ?: emptyArray()))
                }
            } as SharedPreferences
        }

        val state = MatrixSettingsState(observablePrefs)
        assertEquals(0L, state.snapshot.value.revision)

        observablePrefs.edit().putInt(MatrixPrefs.LIST_COLUMNS, 4).apply()
        assertEquals(1L, state.snapshot.value.revision)

        state.refresh()
        assertEquals(2L, state.snapshot.value.revision)
    }
}

package dev.rootbox.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class BackupStore(context: Context) {
    private val prefs = context.getSharedPreferences("rootbox_prefs", Context.MODE_PRIVATE)

    fun loadSuConfig(): SuConfig {
        val customPath = prefs.getString(KEY_CUSTOM_SU_PATH, "") ?: ""
        val modeName = prefs.getString(KEY_SU_MODE, SuInvocationMode.AUTO.name) ?: SuInvocationMode.AUTO.name
        val mode = SuInvocationMode.entries.firstOrNull { it.name == modeName } ?: SuInvocationMode.AUTO
        return SuConfig(customSuPath = customPath, invocationMode = mode)
    }

    fun saveSuConfig(config: SuConfig) {
        prefs.edit()
            .putString(KEY_CUSTOM_SU_PATH, config.customSuPath.trim())
            .putString(KEY_SU_MODE, config.invocationMode.name)
            .apply()
    }

    fun loadJsonArray(key: String): JSONArray {
        val raw = prefs.getString(key, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }

    fun saveJsonArray(key: String, array: JSONArray) {
        prefs.edit().putString(key, array.toString()).apply()
    }

    fun loadJsonObject(key: String): JSONObject? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    fun saveJsonObject(key: String, obj: JSONObject) {
        prefs.edit().putString(key, obj.toString()).apply()
    }

    fun getString(key: String, default: String = ""): String = prefs.getString(key, default) ?: default

    fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    companion object {
        private const val KEY_CUSTOM_SU_PATH = "custom_su_path"
        private const val KEY_SU_MODE = "su_invocation_mode"
        const val KEY_SAVED_SCRIPTS = "saved_scripts_v1"
        const val KEY_SCRIPT_HISTORY = "script_history_v1"
        const val KEY_DEBLOAT_LOG = "debloat_log_v1"
    }
}

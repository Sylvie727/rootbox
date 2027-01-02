package dev.rootbox.app.core

import android.content.Context
import dev.rootbox.app.features.safety.ChangeRecord
import dev.rootbox.app.features.safety.ChangeStatus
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

    fun loadChangeJournal(): List<ChangeRecord> {
        val rows = loadJsonArray(KEY_CHANGE_JOURNAL)
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val status = runCatching { ChangeStatus.valueOf(row.optString("status")) }
                    .getOrDefault(ChangeStatus.APPLIED)
                add(
                    ChangeRecord(
                        id = row.optString("id"),
                        title = row.optString("title"),
                        oldValue = row.optString("oldValue"),
                        newValue = row.optString("newValue"),
                        timestampMs = row.optLong("timestampMs"),
                        restoreCommand = row.optString("restoreCommand"),
                        risky = row.optBoolean("risky"),
                        rollbackAtMs = row.optLong("rollbackAtMs"),
                        status = status
                    )
                )
            }
        }
    }

    fun saveChangeJournal(records: List<ChangeRecord>) {
        val rows = JSONArray()
        records.take(100).forEach { record ->
            rows.put(
                JSONObject()
                    .put("id", record.id)
                    .put("title", record.title)
                    .put("oldValue", record.oldValue)
                    .put("newValue", record.newValue)
                    .put("timestampMs", record.timestampMs)
                    .put("restoreCommand", record.restoreCommand)
                    .put("risky", record.risky)
                    .put("rollbackAtMs", record.rollbackAtMs)
                    .put("status", record.status.name)
            )
        }
        saveJsonArray(KEY_CHANGE_JOURNAL, rows)
    }

    companion object {
        private const val KEY_CUSTOM_SU_PATH = "custom_su_path"
        private const val KEY_SU_MODE = "su_invocation_mode"
        const val KEY_SAVED_SCRIPTS = "saved_scripts_v1"
        const val KEY_SCRIPT_HISTORY = "script_history_v1"
        const val KEY_DEBLOAT_LOG = "debloat_log_v1"
        private const val KEY_CHANGE_JOURNAL = "change_journal_v1"
    }
}

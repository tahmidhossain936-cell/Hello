package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.BackupFrequency
import com.example.data.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.helloDataStore: DataStore<Preferences> by preferencesDataStore(name = "hello_settings")

data class AppPreferences(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val notifyPrivateMessages: Boolean = true,
    val notifyGroupMessages: Boolean = true,
    val notifyCalls: Boolean = true,
    val notifyStatus: Boolean = true,
    val backupFrequency: BackupFrequency = BackupFrequency.OFF,
    val includeBackupAttachments: Boolean = false,
    val lastBackupAtMillis: Long = 0L,
    val lastBackupStatus: String = "Never backed up",
    val lastBackupError: String? = null
)

class PreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.helloDataStore

    val preferencesFlow: Flow<AppPreferences> = dataStore.data.map { prefs ->
        val theme = ThemePreference.entries.firstOrNull { it.name == prefs[KEY_THEME] }
            ?: ThemePreference.SYSTEM
        val freq = BackupFrequency.entries.firstOrNull { it.name == prefs[KEY_BACKUP_FREQ] }
            ?: BackupFrequency.OFF
        AppPreferences(
            theme = theme,
            notifyPrivateMessages = prefs[KEY_NOTIFY_PRIVATE] ?: true,
            notifyGroupMessages = prefs[KEY_NOTIFY_GROUP] ?: true,
            notifyCalls = prefs[KEY_NOTIFY_CALLS] ?: true,
            notifyStatus = prefs[KEY_NOTIFY_STATUS] ?: true,
            backupFrequency = freq,
            includeBackupAttachments = prefs[KEY_BACKUP_MEDIA] ?: false,
            lastBackupAtMillis = prefs[KEY_LAST_BACKUP_MS] ?: 0L,
            lastBackupStatus = prefs[KEY_LAST_BACKUP_STATUS] ?: "Never backed up",
            lastBackupError = prefs[KEY_LAST_BACKUP_ERROR]
        )
    }

    suspend fun setTheme(theme: ThemePreference) {
        dataStore.edit { it[KEY_THEME] = theme.name }
    }

    suspend fun setNotificationSettings(
        privateMsgs: Boolean,
        groupMsgs: Boolean,
        calls: Boolean,
        status: Boolean
    ) {
        dataStore.edit {
            it[KEY_NOTIFY_PRIVATE] = privateMsgs
            it[KEY_NOTIFY_GROUP] = groupMsgs
            it[KEY_NOTIFY_CALLS] = calls
            it[KEY_NOTIFY_STATUS] = status
        }
    }

    suspend fun setBackupSettings(frequency: BackupFrequency, includeAttachments: Boolean) {
        dataStore.edit {
            it[KEY_BACKUP_FREQ] = frequency.name
            it[KEY_BACKUP_MEDIA] = includeAttachments
        }
    }

    suspend fun recordBackupSuccess(timestampMillis: Long, statusMessage: String) {
        dataStore.edit {
            it[KEY_LAST_BACKUP_MS] = timestampMillis
            it[KEY_LAST_BACKUP_STATUS] = statusMessage
            it.remove(KEY_LAST_BACKUP_ERROR)
        }
    }

    suspend fun recordBackupFailure(errorMessage: String) {
        dataStore.edit {
            it[KEY_LAST_BACKUP_STATUS] = "Backup failed"
            it[KEY_LAST_BACKUP_ERROR] = errorMessage
        }
    }

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_NOTIFY_PRIVATE = booleanPreferencesKey("notify_private")
        private val KEY_NOTIFY_GROUP = booleanPreferencesKey("notify_group")
        private val KEY_NOTIFY_CALLS = booleanPreferencesKey("notify_calls")
        private val KEY_NOTIFY_STATUS = booleanPreferencesKey("notify_status")
        private val KEY_BACKUP_FREQ = stringPreferencesKey("backup_frequency")
        private val KEY_BACKUP_MEDIA = booleanPreferencesKey("backup_include_media")
        private val KEY_LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
        private val KEY_LAST_BACKUP_STATUS = stringPreferencesKey("last_backup_status")
        private val KEY_LAST_BACKUP_ERROR = stringPreferencesKey("last_backup_error")
    }
}

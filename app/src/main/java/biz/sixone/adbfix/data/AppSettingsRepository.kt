package biz.sixone.adbfix.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import biz.sixone.adbfix.AppearanceMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** 应用设置存储；当前只有外观模式。 */
interface AppSettingsRepository {
    val appearance: Flow<AppearanceMode>
    suspend fun setAppearance(mode: AppearanceMode)
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "adbfix_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreAppSettingsRepository(context: Context) : AppSettingsRepository {
    private val dataStore = context.applicationContext.settingsDataStore

    override val appearance: Flow<AppearanceMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            AppearanceMode.fromKey(prefs[KEY_APPEARANCE])
        }

    override suspend fun setAppearance(mode: AppearanceMode) {
        dataStore.edit { prefs -> prefs[KEY_APPEARANCE] = mode.key }
    }

    private companion object {
        val KEY_APPEARANCE = stringPreferencesKey("appearance")
    }
}

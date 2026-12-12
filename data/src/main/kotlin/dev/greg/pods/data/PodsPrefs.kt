package dev.greg.pods.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("pods_prefs")

@Singleton
class PodsPrefs @Inject constructor(@ApplicationContext private val context: Context) {

    /** Only adverts with this model ID are treated as the user's pods. Null = any model. */
    val lockedModelCode: Flow<Int?> = context.dataStore.data.map { it[LOCKED_MODEL] }

    val popupEnabled: Flow<Boolean> = context.dataStore.data.map { it[POPUP_ENABLED] ?: true }

    /** Connect audio to this phone as soon as the case lid opens nearby. */
    val autoConnect: Flow<Boolean> = context.dataStore.data.map { it[AUTO_CONNECT] ?: false }

    suspend fun setAutoConnect(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_CONNECT] = enabled }
    }

    /** Press and hold on this stem opens the phone's assistant instead of switching noise control. */
    val assistantLeft: Flow<Boolean> = context.dataStore.data.map { it[ASSISTANT_LEFT] ?: false }
    val assistantRight: Flow<Boolean> = context.dataStore.data.map { it[ASSISTANT_RIGHT] ?: false }

    suspend fun setAssistant(leftPod: Boolean, enabled: Boolean) {
        context.dataStore.edit { it[if (leftPod) ASSISTANT_LEFT else ASSISTANT_RIGHT] = enabled }
    }

    /** While the phone rings: nod to answer, shake to decline. Off unless the owner turns it on. */
    val headGestures: Flow<Boolean> = context.dataStore.data.map { it[HEAD_GESTURES] ?: false }

    suspend fun setHeadGestures(enabled: Boolean) {
        context.dataStore.edit { it[HEAD_GESTURES] = enabled }
    }

    suspend fun setLockedModelCode(code: Int?) {
        context.dataStore.edit { if (code == null) it.remove(LOCKED_MODEL) else it[LOCKED_MODEL] = code }
    }

    suspend fun setPopupEnabled(enabled: Boolean) {
        context.dataStore.edit { it[POPUP_ENABLED] = enabled }
    }

    private companion object {
        val LOCKED_MODEL = intPreferencesKey("locked_model_code")
        val POPUP_ENABLED = booleanPreferencesKey("popup_enabled")
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val HEAD_GESTURES = booleanPreferencesKey("head_gestures")
        val ASSISTANT_LEFT = booleanPreferencesKey("assistant_left")
        val ASSISTANT_RIGHT = booleanPreferencesKey("assistant_right")
    }
}

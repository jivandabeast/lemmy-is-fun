package dev.lif.app

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.draftData by preferencesDataStore("drafts")

/** Unsent text, one per thing being written. */
class DraftStore(private val context: Context) {
    suspend fun get(key: String): String? = context.draftData.data.first()[stringPreferencesKey(key)]
    suspend fun put(key: String, text: String) { context.draftData.edit { it[stringPreferencesKey(key)] = text } }
    suspend fun remove(key: String) { context.draftData.edit { it.remove(stringPreferencesKey(key)) } }
}

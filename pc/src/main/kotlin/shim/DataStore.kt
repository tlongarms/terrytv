@file:Suppress("PackageDirectoryMismatch")

package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.File
import kotlin.properties.ReadOnlyProperty

/** One settings file per name for the life of the app, as on Android. */
fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> {
    var store: DataStore<Preferences>? = null
    val lock = Any()
    return ReadOnlyProperty { context, _ ->
        synchronized(lock) {
            store ?: PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) {
                File(context.filesDir, "$name.preferences_pb")
            }.also { store = it }
        }
    }
}

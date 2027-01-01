package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.*
import java.io.File
import kotlin.properties.ReadOnlyProperty

/** Les préférences dans le dossier de l'appli ; un seul magasin par dossier. */
fun preferencesDataStore(name: String, corruptionHandler: ReplaceFileCorruptionHandler<Preferences>? = null): ReadOnlyProperty<Context, DataStore<Preferences>> {
    val faits = HashMap<String, DataStore<Preferences>>()
    return ReadOnlyProperty { c, _ -> synchronized(faits) { faits.getOrPut(c.filesDir.path) { PreferenceDataStoreFactory.create(corruptionHandler) { File(c.filesDir, "$name.preferences_pb") } } } }
}

package io.lucarne.tv

object BuildConfig { const val DEBUG = false; const val VERSION_CODE = 13; const val VERSION_NAME = "3.0"; const val DEVICE = "windows"; const val LIGHT = false; const val TMDB_API_KEY = ""; const val FOOTBALLDATA_KEY = ""; const val APISPORTS_KEY = ""; const val TWITCH_CLIENT_ID = ""
    /** Posés à la compilation par les scripts du projet ; sans eux, le bouton Google ne s'affiche pas. */
    val GOOGLE_ID = Google.lu("id"); val GOOGLE_SECRET = Google.lu("secret")
    private object Google { private val p = java.util.Properties().apply { BuildConfig::class.java.getResourceAsStream("/google.properties")?.use { load(it) } }; fun lu(k: String) = p.getProperty(k).orEmpty().trim() }
 }

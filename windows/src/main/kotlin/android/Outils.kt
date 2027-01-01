package android.util

object Log {
    /** Le journal reste dans la console ; rien n'est envoyé. */
    private fun dire(n: String, t: String, m: String): Int { if (System.getProperty("lucarne.journal") != null) println("$n $t $m"); return 0 }
    fun i(t: String, m: String) = dire("I", t, m); fun d(t: String, m: String) = dire("D", t, m); fun w(t: String, m: String, e: Throwable? = null) = dire("W", t, m + (e?.let { " $it" } ?: "")); fun e(t: String, m: String, e: Throwable? = null) = dire("E", t, m + (e?.let { " $it" } ?: ""))
}
object Base64 {
    const val NO_WRAP = 2; const val DEFAULT = 0
    fun encodeToString(b: ByteArray, f: Int): String = java.util.Base64.getEncoder().encodeToString(b)
    fun decode(s: String, f: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(s)
}
enum class JsonToken { BEGIN_ARRAY, END_ARRAY, BEGIN_OBJECT, END_OBJECT, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }
/** La lecture au fil de l'eau du catalogue : Gson est l'original de celle d'Android. */
class JsonReader(r: java.io.Reader) : java.io.Closeable {
    private val g = com.google.gson.stream.JsonReader(r)
    var isLenient: Boolean get() = g.strictness == com.google.gson.Strictness.LENIENT; set(v) { g.strictness = if (v) com.google.gson.Strictness.LENIENT else com.google.gson.Strictness.LEGACY_STRICT }
    fun beginArray() = g.beginArray(); fun endArray() = g.endArray(); fun beginObject() = g.beginObject(); fun endObject() = g.endObject(); fun hasNext() = g.hasNext(); fun peek() = JsonToken.valueOf(g.peek().name)
    fun nextName(): String = g.nextName(); fun nextString(): String = g.nextString(); fun nextInt() = g.nextInt(); fun nextLong() = g.nextLong(); fun nextDouble() = g.nextDouble(); fun nextBoolean() = g.nextBoolean(); fun nextNull() = g.nextNull(); fun skipValue() = g.skipValue()
    override fun close() = g.close()
}

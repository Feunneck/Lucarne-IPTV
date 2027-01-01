package android.os

object Build { object VERSION { const val SDK_INT = 24 }; object VERSION_CODES { const val O = 26 }; const val MANUFACTURER = "PC"; const val BRAND = "PC"; const val DEVICE = "PC"; val MODEL: String by lazy { System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() } ?: "Ordinateur" } }
object SystemClock { fun elapsedRealtime() = System.nanoTime() / 1_000_000; fun uptimeMillis() = elapsedRealtime() }
object Process { const val THREAD_PRIORITY_BACKGROUND = 10; const val THREAD_PRIORITY_DEFAULT = 0; fun myTid() = 0; fun getThreadPriority(t: Int) = 0
    fun setThreadPriority(p: Int) { Thread.currentThread().priority = if (p >= 10) Thread.MIN_PRIORITY else Thread.NORM_PRIORITY } }

package io.lucarne.tv.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager

object A11yTrim {
    private val composeView: Class<*>? by lazy { runCatching { Class.forName("androidx.compose.ui.platform.AndroidComposeView") }.getOrNull() }
    private val delegate: Class<*>? by lazy { runCatching { Class.forName("androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat") }.getOrNull() }

    fun install(activity: Activity) {
        val am = activity.getSystemService(AccessibilityManager::class.java) ?: return
        val decor = activity.window.decorView
        val again = { decor.post { apply(decor, am) } }
        decor.post { apply(decor, am) }
        // Compose remet la liste complète à chaque changement d'état : on refiltre juste après lui
        am.addAccessibilityStateChangeListener { again() }
        am.addTouchExplorationStateChangeListener { again() }
        if (Build.VERSION.SDK_INT >= 33) am.addAccessibilityServicesStateChangeListener(activity.mainExecutor) { again() }
    }

    /** À rappeler quand l'écran est recréé (retour au premier plan). */
    fun refresh(activity: Activity) {
        val am = activity.getSystemService(AccessibilityManager::class.java) ?: return
        activity.window.decorView.let { d -> d.post { apply(d, am) } }
    }

    private fun apply(root: View, am: AccessibilityManager) = runCatching {
        val cv = composeView ?: return@runCatching
        val dc = delegate ?: return@runCatching
        val kept = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .filter { it.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0 }
        val listField = dc.getDeclaredField("enabledServices").apply { isAccessible = true }
        val delegateField = cv.declaredFields.firstOrNull { it.type == dc }?.apply { isAccessible = true } ?: return@runCatching
        composeViews(root, cv).forEach { v -> delegateField.get(v)?.let { listField.set(it, kept) } }
    }

    private fun composeViews(v: View, cv: Class<*>): List<View> = when {
        cv.isInstance(v) -> listOf(v)
        v is ViewGroup -> (0 until v.childCount).flatMap { composeViews(v.getChildAt(it), cv) }
        else -> emptyList()
    }
}

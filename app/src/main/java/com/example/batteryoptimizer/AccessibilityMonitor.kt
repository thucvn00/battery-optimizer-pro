package com.example.batteryoptimizer

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * AccessibilityService used strictly to observe the currently visible foreground app
 * and track how long it has been open for the Resource Monitor overlay.
 */
class AccessibilityMonitor : AccessibilityService() {

    data class ForegroundAppInfo(
        val packageName: String? = null,
        val appLabel: String = "N/A",
        val openedAtMs: Long = 0L
    )

    companion object {
        private val _foregroundApp = MutableStateFlow(ForegroundAppInfo())
        val foregroundApp: StateFlow<ForegroundAppInfo> = _foregroundApp.asStateFlow()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isAccessibilityEnabledInSettings(context: Context): Boolean {
            val expectedComponent = "${context.packageName}/${AccessibilityMonitor::class.java.name}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = splitter.next()
                if (component.equals(expectedComponent, ignoreCase = true)) {
                    return true
                }
            }
            return false
        }

        fun resetSession() {
            _foregroundApp.value = ForegroundAppInfo()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui") return

        val current = _foregroundApp.value
        if (current.packageName != pkg) {
            val label = resolveAppLabel(pkg)
            _foregroundApp.value = ForegroundAppInfo(
                packageName = pkg,
                appLabel = label,
                openedAtMs = System.currentTimeMillis()
            )
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        _isConnected.value = false
        super.onDestroy()
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }
}

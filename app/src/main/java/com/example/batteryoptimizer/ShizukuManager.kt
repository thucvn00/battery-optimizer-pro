package com.example.batteryoptimizer

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Manages Shizuku availability and explicit user-granted permission.
 * Never bypasses Android or Shizuku permission prompts.
 */
class ShizukuManager {

    companion object {
        const val REQUEST_CODE_SHIZUKU = 1001
    }

    private var permissionResultListener: Shizuku.OnRequestPermissionResultListener? = null
    private var binderListener: Shizuku.OnBinderReceivedListener? = null
    private var binderDeadListener: Shizuku.OnBinderDeadListener? = null

    fun registerListeners(onStateChanged: () -> Unit) {
        permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                onStateChanged()
            }
        }.also { Shizuku.addRequestPermissionResultListener(it) }

        binderListener = Shizuku.OnBinderReceivedListener {
            onStateChanged()
        }.also { Shizuku.addBinderReceivedListener(it) }

        binderDeadListener = Shizuku.OnBinderDeadListener {
            onStateChanged()
        }.also { Shizuku.addBinderDeadListener(it) }
    }

    fun unregisterListeners() {
        permissionResultListener?.let { Shizuku.removeRequestPermissionResultListener(it) }
        binderListener?.let { Shizuku.removeBinderReceivedListener(it) }
        binderDeadListener?.let { Shizuku.removeBinderDeadListener(it) }
    }

    fun isBinderAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean {
        if (!isBinderAvailable()) return false
        return try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun requestPermission(): Boolean {
        if (!isBinderAvailable()) return false
        return try {
            if (Shizuku.isPreV11()) {
                false
            } else if (!hasPermission()) {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
                true
            } else {
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun getStatusLabel(): String = when {
        !isBinderAvailable() -> "Chưa chạy (mở app Shizuku để kích hoạt)"
        hasPermission() -> "Đã cấp quyền"
        else -> "Sẵn sàng (chưa cấp quyền)"
    }
}

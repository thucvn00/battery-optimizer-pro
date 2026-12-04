package com.example.batteryoptimizer

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Handles FINAL CLEANUP:
 * 1. Stops all videos, audio, CRT overlay, resource monitor, ForegroundService, and notifications.
 * 2. Resets AccessibilityMonitor session state.
 * 3. Presents an explicit confirmation dialog for optional user-confirmed Uninstall (Package Installer)
 *    or Reboot guidance (Android power menu). Never bypasses system confirmation dialogs.
 */
object CleanupManager {

    fun performSessionCleanup(context: Context) {
        // Stop OverlayService & all ExoPlayers/overlays
        val stopIntent = Intent(context, OverlayService::class.java).apply {
            action = OverlayService.ACTION_STOP_ALL
        }
        context.startService(stopIntent)

        // Cancel app notifications
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(OverlayService.NOTIFICATION_ID)

        // Reset AccessibilityMonitor session tracking
        AccessibilityMonitor.resetSession()
    }

    fun showFinalCleanupDialog(context: Context, shizukuManager: ShizukuManager) {
        performSessionCleanup(context)

        MaterialAlertDialogBuilder(context)
            .setTitle("Hoàn tất dọn dẹp phiên")
            .setMessage(
                "Đã dừng toàn bộ video, âm thanh MP3, CRT Overlay, Resource Monitor và Foreground Service.\n\n" +
                    "Bạn có muốn gỡ cài đặt ứng dụng qua trình cài đặt Android hoặc xem hướng dẫn khởi động lại thiết bị không?"
            )
            .setPositiveButton("Gỡ ứng dụng") { _, _ ->
                launchPackageInstallerUninstall(context)
            }
            .setNeutralButton("Khởi động lại") { _, _ ->
                showRebootConfirmationDialog(context, shizukuManager)
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    fun launchPackageInstallerUninstall(context: Context) {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun showRebootConfirmationDialog(context: Context, shizukuManager: ShizukuManager) {
        val shizukuNote = if (shizukuManager.hasPermission()) {
            "Shizuku đang hoạt động, nhưng để đảm bảo an toàn hệ thống và tuân thủ quyền hạn Android thông thường, vui lòng tự xác nhận khởi động lại qua menu nguồn."
        } else {
            "Ứng dụng không có quyền hệ thống để tự khởi động lại thiết bị."
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Xác nhận khởi động lại")
            .setMessage(
                "$shizukuNote\n\n" +
                    "Hướng dẫn: Nhấn giữ nút Nguồn (hoặc Nguồn + Tăng âm lượng trên Android mới) và chọn 'Khởi động lại' (Restart)."
            )
            .setPositiveButton("Đã hiểu", null)
            .show()
    }
}

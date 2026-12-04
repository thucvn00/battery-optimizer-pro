package com.example.batteryoptimizer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.batteryoptimizer.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var resourceMonitor: ResourceMonitor
    private val shizukuManager = ShizukuManager()

    private var simJob: Job? = null
    private var simulatedBatteryPct = 85

    private var pickedVideo1Uri: Uri? = null
    private var pickedVideo2Uri: Uri? = null
    private var pickedAudioUri: Uri? = null
    private var pendingPickTarget = 0

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionSummary()
    }

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            when (pendingPickTarget) {
                1 -> pickedVideo1Uri = uri
                2 -> pickedVideo2Uri = uri
                3 -> pickedAudioUri = uri
            }
            Toast.makeText(this, "Đã chọn file media #$pendingPickTarget", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        resourceMonitor = ResourceMonitor(this)
        shizukuManager.registerListeners {
            runOnUiThread { refreshPermissionSummary() }
        }

        setupControls()
        observeState()
        startLocalMetricsLoop()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionSummary()
    }

    override fun onDestroy() {
        shizukuManager.unregisterListeners()
        super.onDestroy()
    }

    private fun setupControls() {
        binding.btnCrtGreen.isChecked = true

        binding.btnGrantOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Đã có quyền Overlay", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnGrantAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnGrantShizuku.setOnClickListener {
            val ok = shizukuManager.requestPermission()
            if (!ok) {
                Toast.makeText(
                    this,
                    "Shizuku chưa chạy. Hãy mở ứng dụng Shizuku và khởi động dịch vụ trước.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        binding.btnGrantMedia.setOnClickListener {
            requestRuntimePermissions()
        }

        binding.btnPickMedia.setOnClickListener {
            showMediaPickerChoiceDialog()
        }

        binding.btnStartOptimization.setOnClickListener {
            startOptimizationSession()
        }

        binding.btnStopAll.setOnClickListener {
            stopAllSession()
        }

        binding.btnFinalCleanup.setOnClickListener {
            simJob?.cancel()
            binding.progressOptimization.setProgressCompat(0, true)
            binding.tvProgressPercent.text = "0%"
            CleanupManager.showFinalCleanupDialog(this, shizukuManager)
        }

        binding.switchResourceMonitor.setOnCheckedChangeListener { _, isChecked ->
            sendServiceOptionUpdate(OverlayService.EXTRA_SHOW_MONITOR, isChecked)
        }

        binding.switchAudio.setOnCheckedChangeListener { _, isChecked ->
            sendServiceOptionUpdate(OverlayService.EXTRA_ENABLE_AUDIO, isChecked)
        }

        binding.switchCrtOverlay.setOnCheckedChangeListener { _, isChecked ->
            sendServiceOptionUpdate(OverlayService.EXTRA_ENABLE_CRT, isChecked)
        }

        binding.sliderCrtIntensity.addOnChangeListener { _, value, _ ->
            binding.tvCrtIntensityLabel.text = "Cường độ CRT / Glitch: ${value.toInt()}%"
            if (OverlayService.isSessionRunning.value) {
                val intent = Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_UPDATE_OPTIONS
                    putExtra(OverlayService.EXTRA_CRT_INTENSITY, value / 100f)
                }
                startService(intent)
            }
        }

        binding.toggleCrtColor.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val blue = checkedId == R.id.btnCrtBlue
            sendServiceOptionUpdate(OverlayService.EXTRA_CRT_COLOR_BLUE, blue)
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    OverlayService.isSessionRunning.collect { running ->
                        binding.tvSessionStatus.text = if (running) {
                            "Trạng thái: Đang tối ưu mô phỏng & phát media đồng thời"
                        } else {
                            "Trạng thái: Sẵn sàng"
                        }
                        binding.btnStartOptimization.isEnabled = !running
                    }
                }
                launch {
                    OverlayService.decoderError.collect { err ->
                        if (err != null) {
                            binding.tvDecoderWarning.visibility = View.VISIBLE
                            binding.tvDecoderWarning.text = err
                        } else {
                            binding.tvDecoderWarning.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun startLocalMetricsLoop() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val snap = resourceMonitor.captureSnapshot()
                    binding.tvRealBattery.text = "Pin thực & Nhiệt độ: ${snap.batterySummary}"
                    binding.tvRealRam.text = "RAM hệ thống: ${snap.ramSummary}"
                    binding.tvRealCpu.text = "CPU tổng thể: ${snap.cpuSummary}"
                    binding.tvForegroundApp.text =
                        "App đang mở: ${snap.foregroundAppName} (${snap.foregroundDurationSec}s)"
                    delay(1000L)
                }
            }
        }
    }

    private fun startOptimizationSession() {
        if (!Settings.canDrawOverlays(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Cần cấp quyền Lớp phủ (Overlay)")
                .setMessage("Ứng dụng cần quyền hiển thị trên ứng dụng khác để mở Resource Monitor, 2 cửa sổ video và hiệu ứng CRT.")
                .setPositiveButton("Mở Cài đặt") { _, _ ->
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
                .setNegativeButton("Hủy", null)
                .show()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestRuntimePermissions()
        }

        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START_SESSION
            putExtra(OverlayService.EXTRA_SHOW_MONITOR, binding.switchResourceMonitor.isChecked)
            putExtra(OverlayService.EXTRA_ENABLE_AUDIO, binding.switchAudio.isChecked)
            putExtra(OverlayService.EXTRA_ENABLE_CRT, binding.switchCrtOverlay.isChecked)
            putExtra(OverlayService.EXTRA_CRT_INTENSITY, binding.sliderCrtIntensity.value / 100f)
            putExtra(OverlayService.EXTRA_CRT_COLOR_BLUE, binding.btnCrtBlue.isChecked)
            putExtra(OverlayService.EXTRA_LOW_RES, binding.switchLowResolution.isChecked)
            pickedVideo1Uri?.let { putExtra(OverlayService.EXTRA_VIDEO1_URI, it.toString()) }
            pickedVideo2Uri?.let { putExtra(OverlayService.EXTRA_VIDEO2_URI, it.toString()) }
            pickedAudioUri?.let { putExtra(OverlayService.EXTRA_AUDIO_URI, it.toString()) }
        }
        ContextCompat.startForegroundService(this, intent)

        startSimulatedProgressAnimation()
    }

    private fun stopAllSession() {
        simJob?.cancel()
        binding.progressOptimization.setProgressCompat(0, true)
        binding.tvProgressPercent.text = "0%"
        binding.tvSimulatedBattery.text = "85% (Mô phỏng)"
        CleanupManager.performSessionCleanup(this)
    }

    private fun startSimulatedProgressAnimation() {
        simJob?.cancel()
        simulatedBatteryPct = 85
        simJob = lifecycleScope.launch {
            for (p in 1..100) {
                binding.progressOptimization.setProgressCompat(p, true)
                binding.tvProgressPercent.text = "$p%"
                if (p % 7 == 0 && simulatedBatteryPct < 99) {
                    simulatedBatteryPct++
                    binding.tvSimulatedBattery.text = "$simulatedBatteryPct% (Mô phỏng)"
                }
                delay(180L)
            }
        }
    }

    private fun sendServiceOptionUpdate(extraKey: String, value: Boolean) {
        if (!OverlayService.isSessionRunning.value) return
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_UPDATE_OPTIONS
            putExtra(extraKey, value)
        }
        startService(intent)
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun showMediaPickerChoiceDialog() {
        val items = arrayOf(
            "Chọn video.mp4 (Cửa sổ 1)",
            "Chọn video1.mp4 (Cửa sổ 2)",
            "Chọn audio.mp3 (Âm thanh nền)",
            "Khôi phục về 3 file mặc định trong app"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Chọn tệp Media")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        pendingPickTarget = 1
                        pickMediaLauncher.launch(arrayOf("video/*"))
                    }
                    1 -> {
                        pendingPickTarget = 2
                        pickMediaLauncher.launch(arrayOf("video/*"))
                    }
                    2 -> {
                        pendingPickTarget = 3
                        pickMediaLauncher.launch(arrayOf("audio/*"))
                    }
                    3 -> {
                        pickedVideo1Uri = null
                        pickedVideo2Uri = null
                        pickedAudioUri = null
                        Toast.makeText(this, "Đã đặt lại file mặc định res/raw", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun refreshPermissionSummary() {
        val overlayOk = Settings.canDrawOverlays(this)
        val accOk = AccessibilityMonitor.isAccessibilityEnabledInSettings(this)
        val shizukuStatus = shizukuManager.getStatusLabel()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        binding.tvPermissionsSummary.text = buildString {
            appendLine("• Overlay (SYSTEM_ALERT_WINDOW): ${if (overlayOk) "Đã cấp" else "Chưa cấp"}")
            appendLine("• Trợ năng (Accessibility): ${if (accOk) "Đã bật" else "Chưa bật"}")
            appendLine("• Shizuku: $shizukuStatus")
            append("• Thông báo: ${if (notifOk) "Đã cấp" else "Chưa cấp"}")
        }
    }
}

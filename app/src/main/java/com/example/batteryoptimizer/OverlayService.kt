package com.example.batteryoptimizer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground Service managing:
 * 1. Resource Monitor floating HUD
 * 2. Simultaneous video1 & video2 floating windows
 * 3. Independent audio.mp3 playback
 * 4. CRT / Glitch overlay (non-touchable, does not cover navigation/system bars)
 */
class OverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "battery_optimizer_session"
        const val NOTIFICATION_ID = 2001

        const val ACTION_START_SESSION = "com.example.batteryoptimizer.START_SESSION"
        const val ACTION_STOP_ALL = "com.example.batteryoptimizer.STOP_ALL"
        const val ACTION_UPDATE_OPTIONS = "com.example.batteryoptimizer.UPDATE_OPTIONS"
        const val ACTION_SET_MEDIA_URIS = "com.example.batteryoptimizer.SET_MEDIA_URIS"

        const val EXTRA_SHOW_MONITOR = "extra_show_monitor"
        const val EXTRA_ENABLE_AUDIO = "extra_enable_audio"
        const val EXTRA_ENABLE_CRT = "extra_enable_crt"
        const val EXTRA_CRT_INTENSITY = "extra_crt_intensity"
        const val EXTRA_CRT_COLOR_BLUE = "extra_crt_color_blue"
        const val EXTRA_LOW_RES = "extra_low_res"
        const val EXTRA_VIDEO1_URI = "extra_video1_uri"
        const val EXTRA_VIDEO2_URI = "extra_video2_uri"
        const val EXTRA_AUDIO_URI = "extra_audio_uri"

        private val _isSessionRunning = MutableStateFlow(false)
        val isSessionRunning: StateFlow<Boolean> = _isSessionRunning.asStateFlow()

        private val _decoderError = MutableStateFlow<String?>(null)
        val decoderError: StateFlow<String?> = _decoderError.asStateFlow()

        private val _latestSnapshot = MutableStateFlow<ResourceMonitor.SystemSnapshot?>(null)
        val latestSnapshot: StateFlow<ResourceMonitor.SystemSnapshot?> = _latestSnapshot.asStateFlow()
    }

    private lateinit var windowManager: WindowManager
    private lateinit var resourceMonitor: ResourceMonitor
    private lateinit var mediaManager: MediaManager

    private var monitorView: View? = null
    private var video1View: View? = null
    private var video2View: View? = null
    private var crtOverlay: CRTOverlay? = null

    private val handler = Handler(Looper.getMainLooper())
    private val monitorTickRunnable = object : Runnable {
        override fun run() {
            val snap = resourceMonitor.captureSnapshot()
            _latestSnapshot.value = snap
            updateMonitorUi(snap)
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        resourceMonitor = ResourceMonitor(this)
        mediaManager = MediaManager(this) { errorMsg ->
            _decoderError.value = errorMsg
        }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_SESSION -> {
                startForeground(NOTIFICATION_ID, buildNotification("Phiên tối ưu & Media đang chạy"))
                _decoderError.value = null

                val showMonitor = intent.getBooleanExtra(EXTRA_SHOW_MONITOR, true)
                val enableAudio = intent.getBooleanExtra(EXTRA_ENABLE_AUDIO, true)
                val enableCrt = intent.getBooleanExtra(EXTRA_ENABLE_CRT, true)
                val crtIntensity = intent.getFloatExtra(EXTRA_CRT_INTENSITY, 0.75f)
                val crtBlue = intent.getBooleanExtra(EXTRA_CRT_COLOR_BLUE, false)
                val lowRes = intent.getBooleanExtra(EXTRA_LOW_RES, false)

                applyCustomUris(intent)
                startSession(showMonitor, enableAudio, enableCrt, crtIntensity, crtBlue, lowRes)
            }

            ACTION_UPDATE_OPTIONS -> {
                if (intent.hasExtra(EXTRA_SHOW_MONITOR)) {
                    setMonitorVisible(intent.getBooleanExtra(EXTRA_SHOW_MONITOR, true))
                }
                if (intent.hasExtra(EXTRA_ENABLE_AUDIO)) {
                    mediaManager.setAudioEnabled(intent.getBooleanExtra(EXTRA_ENABLE_AUDIO, true))
                }
                if (intent.hasExtra(EXTRA_ENABLE_CRT)) {
                    setCrtVisible(intent.getBooleanExtra(EXTRA_ENABLE_CRT, true))
                }
                if (intent.hasExtra(EXTRA_CRT_INTENSITY)) {
                    crtOverlay?.intensity = intent.getFloatExtra(EXTRA_CRT_INTENSITY, 0.75f)
                }
                if (intent.hasExtra(EXTRA_CRT_COLOR_BLUE)) {
                    val isBlue = intent.getBooleanExtra(EXTRA_CRT_COLOR_BLUE, false)
                    crtOverlay?.colorMode =
                        if (isBlue) CRTOverlay.ColorMode.BLUE else CRTOverlay.ColorMode.GREEN
                }
            }

            ACTION_SET_MEDIA_URIS -> applyCustomUris(intent)

            ACTION_STOP_ALL -> {
                stopAllAndFinish()
            }
        }
        return START_NOT_STICKY
    }

    private fun applyCustomUris(intent: Intent) {
        intent.getStringExtra(EXTRA_VIDEO1_URI)?.let { mediaManager.customVideo1Uri = Uri.parse(it) }
        intent.getStringExtra(EXTRA_VIDEO2_URI)?.let { mediaManager.customVideo2Uri = Uri.parse(it) }
        intent.getStringExtra(EXTRA_AUDIO_URI)?.let { mediaManager.customAudioUri = Uri.parse(it) }
    }

    private fun startSession(
        showMonitor: Boolean,
        enableAudio: Boolean,
        enableCrt: Boolean,
        crtIntensity: Float,
        crtBlue: Boolean,
        lowRes: Boolean
    ) {
        if (!Settings.canDrawOverlays(this)) {
            _decoderError.value = "Thiếu quyền SYSTEM_ALERT_WINDOW để hiển thị cửa sổ nổi."
            stopSelf()
            return
        }

        // Clear any previous views before starting fresh
        removeAllOverlays()

        // 1. Resource Monitor HUD
        if (showMonitor) {
            addMonitorOverlay()
        }

        // 2. Two simultaneous video windows (side-by-side / partially overlapping)
        val tex1 = addVideoWindow(
            title = "video.mp4",
            x = 24,
            y = 220,
            onClose = {
                mediaManager.stopVideo1()
                removeViewSafely(video1View)
                video1View = null
            }
        ) { view -> video1View = view }

        val tex2 = addVideoWindow(
            title = "video1.mp4",
            x = 240,
            y = 320,
            onClose = {
                mediaManager.stopVideo2()
                removeViewSafely(video2View)
                video2View = null
            }
        ) { view -> video2View = view }

        // 3. Start both videos + audio simultaneously
        mediaManager.startAll(tex1, tex2, lowRes, enableAudio)

        // 4. CRT / Glitch Overlay on top (non-touchable, respects system bars)
        if (enableCrt) {
            addCrtOverlay(crtIntensity, crtBlue)
        }

        _isSessionRunning.value = true
        handler.removeCallbacks(monitorTickRunnable)
        handler.post(monitorTickRunnable)
    }

    private fun addMonitorOverlay() {
        if (monitorView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_resource_monitor, null)
        val params = createOverlayParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            x = 24,
            y = 48,
            touchable = true
        )
        view.findViewById<View>(R.id.btnCloseMonitor).setOnClickListener {
            setMonitorVisible(false)
        }
        makeDraggable(view, params)
        windowManager.addView(view, params)
        monitorView = view
    }

    private fun setMonitorVisible(visible: Boolean) {
        if (visible) {
            if (Settings.canDrawOverlays(this)) addMonitorOverlay()
        } else {
            removeViewSafely(monitorView)
            monitorView = null
        }
    }

    private fun addVideoWindow(
        title: String,
        x: Int,
        y: Int,
        onClose: () -> Unit,
        assignRef: (View) -> Unit
    ): TextureView {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_video_window, null)
        val params = createOverlayParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            x = x,
            y = y,
            touchable = true
        )
        view.findViewById<TextView>(R.id.tvVideoTitle).text = title
        view.findViewById<View>(R.id.btnCloseVideo).setOnClickListener { onClose() }
        makeDraggable(view.findViewById(R.id.videoHeader), params, rootToMove = view)
        windowManager.addView(view, params)
        assignRef(view)
        return view.findViewById(R.id.textureView)
    }

    private fun addCrtOverlay(intensity: Float, blueMode: Boolean) {
        if (crtOverlay != null) return
        val crt = CRTOverlay(this).apply {
            this.intensity = intensity
            this.colorMode = if (blueMode) CRTOverlay.ColorMode.BLUE else CRTOverlay.ColorMode.GREEN
        }
        // Keep FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE and default window bounds
        // so navigation bar, status bar notifications, and permission dialogs remain usable.
        val params = createOverlayParams(
            width = WindowManager.LayoutParams.MATCH_PARENT,
            height = WindowManager.LayoutParams.MATCH_PARENT,
            x = 0,
            y = 0,
            touchable = false
        )
        windowManager.addView(crt, params)
        crt.startEffect()
        crtOverlay = crt
    }

    private fun setCrtVisible(visible: Boolean) {
        if (visible) {
            if (Settings.canDrawOverlays(this)) {
                addCrtOverlay(crtOverlay?.intensity ?: 0.75f, crtOverlay?.colorMode == CRTOverlay.ColorMode.BLUE)
            }
        } else {
            crtOverlay?.stopEffect()
            removeViewSafely(crtOverlay)
            crtOverlay = null
        }
    }

    private fun createOverlayParams(
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        touchable: Boolean
    ): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = if (touchable) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }

        return WindowManager.LayoutParams(width, height, type, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
    }

    private fun makeDraggable(
        dragHandle: View,
        params: WindowManager.LayoutParams,
        rootToMove: View = dragHandle
    ) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f

        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    if (rootToMove.isAttachedToWindow) {
                        windowManager.updateViewLayout(rootToMove, params)
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun updateMonitorUi(snap: ResourceMonitor.SystemSnapshot) {
        val view = monitorView ?: return
        view.findViewById<TextView>(R.id.tvOverlayApp).text = "App: ${snap.foregroundAppName}"
        view.findViewById<TextView>(R.id.tvOverlayDuration).text = "Mở: ${snap.foregroundDurationSec}s"
        view.findViewById<TextView>(R.id.tvOverlayRam).text = "RAM: ${snap.ramSummary}"
        view.findViewById<TextView>(R.id.tvOverlayCpu).text = "CPU: ${snap.cpuSummary}"
        view.findViewById<TextView>(R.id.tvOverlayBattery).text = "Pin: ${snap.batterySummary}"
    }

    private fun stopAllAndFinish() {
        handler.removeCallbacks(monitorTickRunnable)
        mediaManager.releaseAll()
        removeAllOverlays()
        _isSessionRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun removeAllOverlays() {
        crtOverlay?.stopEffect()
        removeViewSafely(crtOverlay)
        crtOverlay = null

        removeViewSafely(video1View)
        video1View = null

        removeViewSafely(video2View)
        video2View = null

        removeViewSafely(monitorView)
        monitorView = null
    }

    private fun removeViewSafely(view: View?) {
        if (view != null && view.isAttachedToWindow) {
            try {
                windowManager.removeView(view)
            } catch (_: Throwable) {
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, OverlayService::class.java).apply {
            action = ACTION_STOP_ALL
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "STOP ALL", stopPending)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(monitorTickRunnable)
        mediaManager.releaseAll()
        removeAllOverlays()
        _isSessionRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

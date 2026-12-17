package com.example.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.JarvisAiService
import com.example.ai.JarvisAiStreamEvent
import com.example.ai.JarvisTaskAction
import com.example.ai.isFirebaseConfigured
import com.example.ai.safeAuthOrNull
import com.example.ai.safeFirestoreOrNull
import com.example.data.JarvisPreferencesRepository
import com.example.data.JarvisSettings
import com.example.data.TaskRepository
import com.example.device.DeviceActionExecutor
import com.example.device.DeviceActionResult
import com.example.voice.JarvisVoiceEngine
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class JarvisOverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.example.overlay.ACTION_STOP"
        private const val CHANNEL_ID = "jarvis_overlay_channel"
        private const val NOTIFICATION_ID = 7007

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var preferences: JarvisPreferencesRepository
    private lateinit var voiceEngine: JarvisVoiceEngine
    private lateinit var aiService: JarvisAiService
    private lateinit var taskRepository: TaskRepository

    private var bubbleView: ArcBubbleView? = null
    private var expandedCard: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var expandedParams: WindowManager.LayoutParams? = null

    private var statusBadge: TextView? = null
    private var userLineText: TextView? = null
    private var jarvisReplyText: TextView? = null
    private var micActionButton: Button? = null
    private var quickInput: EditText? = null

    private var currentSettings = JarvisSettings()
    private var activeAiJob: Job? = null
    private var isExpanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        preferences = JarvisPreferencesRepository(applicationContext)
        voiceEngine = JarvisVoiceEngine(applicationContext)
        aiService = JarvisAiService()
        val db = safeFirestoreOrNull(getString(R.string.firestore_database_id))
        taskRepository = TaskRepository(db, safeAuthOrNull())

        createNotificationChannel()
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            stopSelf()
            return
        }

        setupFloatingViews()
        observeFlows()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun observeFlows() {
        serviceScope.launch {
            preferences.settings.collect { settings ->
                currentSettings = settings
                voiceEngine.applyVoiceConfig(
                    voiceName = settings.preferredVoiceName,
                    pitch = settings.voicePitch,
                    rate = settings.speechRate,
                    languageCode = settings.selectedLanguageCode,
                )
            }
        }

        serviceScope.launch {
            voiceEngine.isListening.collect { listening ->
                bubbleView?.isActivePulse = listening || voiceEngine.isSpeaking.value
                if (listening) {
                    statusBadge?.text = "LISTENING"
                    micActionButton?.text = "STOP MIC"
                } else if (!voiceEngine.isSpeaking.value && activeAiJob?.isActive != true) {
                    statusBadge?.text = "STANDBY"
                    micActionButton?.text = "TAP TO SPEAK"
                }
            }
        }

        serviceScope.launch {
            voiceEngine.isSpeaking.collect { speaking ->
                bubbleView?.isActivePulse = speaking || voiceEngine.isListening.value
                if (speaking) {
                    statusBadge?.text = "SPEAKING"
                    micActionButton?.text = "MUTE / INTERRUPT"
                } else if (!voiceEngine.isListening.value && activeAiJob?.isActive != true) {
                    statusBadge?.text = "STANDBY"
                    micActionButton?.text = "TAP TO SPEAK"
                }
            }
        }

        serviceScope.launch {
            voiceEngine.partialTranscript.collect { partial ->
                if (partial.isNotBlank()) {
                    userLineText?.text = "${currentSettings.honorific.uppercase()}: $partial"
                }
            }
        }

        serviceScope.launch {
            voiceEngine.finalTranscripts.collect { spoken ->
                submitOverlayQuery(spoken)
            }
        }

        serviceScope.launch {
            voiceEngine.voiceErrors.collect { err ->
                statusBadge?.text = "ALERT"
                jarvisReplyText?.text = err
            }
        }
    }

    private fun submitOverlayQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return

        activeAiJob?.cancel()
        voiceEngine.stopSpeaking()

        statusBadge?.text = "ANALYZING"
        userLineText?.text = "${currentSettings.honorific.uppercase()}: $clean"
        jarvisReplyText?.text = "Processing telemetry…"

        if (!isFirebaseConfigured(applicationContext)) {
            val localCmd = DeviceActionExecutor.tryExecuteLocalCommand(
                applicationContext,
                clean,
                currentSettings.honorific,
            )
            val replyText = localCmd?.first
                ?: "Cloud AI isn't linked in this APK build, ${currentSettings.honorific}. Try \"open YouTube\" or export the APK from AI Studio for full Gemini AI."
            jarvisReplyText?.text = replyText
            if (localCmd?.second?.launched == true) {
                statusBadge?.text = if (currentSettings.isMuted) "STANDBY" else "SPEAKING"
                toggleExpandedPanel(show = false)
            } else if (localCmd?.second?.launched == false) {
                statusBadge?.text = "ALERT"
            } else {
                statusBadge?.text = "OFFLINE"
            }
            if (!currentSettings.isMuted) {
                voiceEngine.speak(replyText)
            }
            return
        }

        val signedIn = safeAuthOrNull()?.currentUser != null

        activeAiJob = serviceScope.launch {
            try {
                aiService.streamReply(
                    userMessage = clean,
                    history = emptyList(),
                    honorific = currentSettings.honorific,
                    languageCode = currentSettings.selectedLanguageCode,
                    tasks = emptyList(),
                    isSignedIn = signedIn,
                ).collect { event ->
                    when (event) {
                        is JarvisAiStreamEvent.Chunk -> {
                            jarvisReplyText?.text = event.partialSpokenText
                        }

                        is JarvisAiStreamEvent.Completed -> {
                            val reply = event.reply
                            jarvisReplyText?.text = reply.spokenReply
                            statusBadge?.text = if (currentSettings.isMuted) "STANDBY" else "SPEAKING"

                            val deviceResult: DeviceActionResult? = when (reply.action) {
                                JarvisTaskAction.NONE -> null
                                JarvisTaskAction.OPEN_APP -> DeviceActionExecutor.openApp(
                                    applicationContext,
                                    reply.actionTarget.ifBlank { clean },
                                )
                                JarvisTaskAction.OPEN_URL -> DeviceActionExecutor.openUrl(
                                    applicationContext,
                                    reply.actionTarget,
                                )
                                JarvisTaskAction.WEB_SEARCH -> DeviceActionExecutor.webSearch(
                                    applicationContext,
                                    reply.actionTarget.ifBlank { clean },
                                )
                                JarvisTaskAction.OPEN_SETTING -> DeviceActionExecutor.openSetting(
                                    applicationContext,
                                    reply.actionTarget,
                                )
                                JarvisTaskAction.ADD_TASK -> {
                                    if (signedIn && reply.taskTitle.isNotBlank()) {
                                        taskRepository.addTask(
                                            title = reply.taskTitle,
                                            notes = reply.taskNotes,
                                            priority = reply.taskPriority,
                                            category = reply.taskCategory,
                                        )
                                    }
                                    null
                                }
                                JarvisTaskAction.COMPLETE_TASK -> {
                                    if (signedIn && reply.targetTaskId.isNotBlank()) {
                                        taskRepository.setTaskCompleted(reply.targetTaskId, true)
                                    }
                                    null
                                }
                                JarvisTaskAction.DELETE_TASK -> {
                                    if (signedIn && reply.targetTaskId.isNotBlank()) {
                                        taskRepository.deleteTask(reply.targetTaskId)
                                    }
                                    null
                                }
                            }

                            if (deviceResult != null) {
                                if (deviceResult.launched) {
                                    toggleExpandedPanel(show = false)
                                } else if (!deviceResult.message.isNullOrBlank()) {
                                    statusBadge?.text = "ALERT"
                                    jarvisReplyText?.text = deviceResult.message
                                }
                            }

                            if (!currentSettings.isMuted) {
                                voiceEngine.speak(reply.spokenReply)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                statusBadge?.text = "ERROR"
                jarvisReplyText?.text = e.localizedMessage ?: "Neural core error."
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatingViews() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val bubblePx = dp(64)
        bubbleParams = WindowManager.LayoutParams(
            bubblePx,
            bubblePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(20)
            y = dp(180)
        }

        bubbleView = ArcBubbleView(this)
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        bubbleView?.setOnTouchListener { _, event ->
            val params = bubbleParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(bubbleView, params) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleExpandedPanel(show = true)
                    }
                    true
                }

                else -> false
            }
        }

        windowManager.addView(bubbleView, bubbleParams)

        expandedParams = WindowManager.LayoutParams(
            dp(304),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
        }

        expandedCard = buildExpandedHudCard()
    }

    private fun buildExpandedHudCard(): LinearLayout {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#EC050B16"))
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.parseColor("#00E5FF"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleText = TextView(this).apply {
            text = "J.A.R.V.I.S. HUD"
            setTextColor(Color.parseColor("#7CF3FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        statusBadge = TextView(this).apply {
            text = "STANDBY"
            setTextColor(Color.parseColor("#10E5A3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(6), dp(2), dp(8), dp(2))
        }

        val minimizeBtn = Button(this).apply {
            text = "—"
            setTextColor(Color.parseColor("#8AB4D0"))
            setBackgroundColor(Color.TRANSPARENT)
            setMinimumWidth(dp(40))
            setMinimumHeight(dp(40))
            setOnClickListener { toggleExpandedPanel(show = false) }
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#FF4D6D"))
            setBackgroundColor(Color.TRANSPARENT)
            setMinimumWidth(dp(40))
            setMinimumHeight(dp(40))
            setOnClickListener { stopSelf() }
        }

        headerRow.addView(titleText)
        headerRow.addView(statusBadge)
        headerRow.addView(minimizeBtn)
        headerRow.addView(closeBtn)

        userLineText = TextView(this).apply {
            text = "Ready over games & apps, ${currentSettings.honorific}."
            setTextColor(Color.parseColor("#8AB4D0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(8), 0, dp(4))
        }

        jarvisReplyText = TextView(this).apply {
            text = "Tap below to speak or enter a quick command."
            setTextColor(Color.parseColor("#E6F4FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(4), 0, dp(10))
        }

        val btnBg = GradientDrawable().apply {
            setColor(Color.parseColor("#143B54"))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.parseColor("#00E5FF"))
        }

        micActionButton = Button(this).apply {
            text = "TAP TO SPEAK"
            setTextColor(Color.parseColor("#7CF3FF"))
            background = btnBg
            setAllCaps(true)
            setOnClickListener {
                if (voiceEngine.isListening.value) {
                    voiceEngine.stopListening()
                } else if (voiceEngine.isSpeaking.value) {
                    voiceEngine.stopSpeaking()
                } else {
                    voiceEngine.startListening()
                }
            }
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }

        val inputBg = GradientDrawable().apply {
            setColor(Color.parseColor("#0C1829"))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.parseColor("#183854"))
        }

        quickInput = EditText(this).apply {
            hint = "Quick command…"
            setHintTextColor(Color.parseColor("#4D728F"))
            setTextColor(Color.parseColor("#E6F4FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = inputBg
            setPadding(dp(10), dp(8), dp(10), dp(8))
            imeOptions = EditorInfo.IME_ACTION_SEND
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnTouchListener { _, _ ->
                enableKeyboardFocus(true)
                false
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val cmd = text.toString()
                    setText("")
                    enableKeyboardFocus(false)
                    submitOverlayQuery(cmd)
                    true
                } else {
                    false
                }
            }
        }

        val sendBtn = Button(this).apply {
            text = "SEND"
            setTextColor(Color.parseColor("#040811"))
            setBackgroundColor(Color.parseColor("#00E5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setOnClickListener {
                val cmd = quickInput?.text?.toString().orEmpty()
                quickInput?.setText("")
                enableKeyboardFocus(false)
                submitOverlayQuery(cmd)
            }
        }

        inputRow.addView(quickInput)
        inputRow.addView(FrameLayout(this).apply { minimumWidth = dp(6) })
        inputRow.addView(sendBtn)

        root.addView(headerRow)
        root.addView(userLineText)
        root.addView(jarvisReplyText)
        root.addView(micActionButton)
        root.addView(inputRow)
        return root
    }

    private fun enableKeyboardFocus(focusable: Boolean) {
        val card = expandedCard ?: return
        val params = expandedParams ?: return
        if (!isExpanded) return
        params.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        runCatching { windowManager.updateViewLayout(card, params) }
    }

    private fun toggleExpandedPanel(show: Boolean) {
        if (show == isExpanded) return
        isExpanded = show
        if (show) {
            runCatching { bubbleView?.let { windowManager.removeView(it) } }
            expandedParams?.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            runCatching { expandedCard?.let { windowManager.addView(it, expandedParams) } }
        } else {
            runCatching { expandedCard?.let { windowManager.removeView(it) } }
            runCatching { bubbleView?.let { windowManager.addView(it, bubbleParams) } }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "J.A.R.V.I.S. Floating HUD",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Keeps the floating J.A.R.V.I.S. voice orb active over apps and games."
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_notif)
            .setContentTitle("J.A.R.V.I.S. Floating HUD Active")
            .setContentText("Tap the floating orb anytime while gaming or browsing.")
            .setContentIntent(openIntent)
            .addAction(0, "Close Overlay", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

    override fun onDestroy() {
        _isRunning.value = false
        runCatching { bubbleView?.let { windowManager.removeView(it) } }
        runCatching { expandedCard?.let { windowManager.removeView(it) } }
        voiceEngine.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    private class ArcBubbleView(context: Context) : View(context) {
        var isActivePulse: Boolean = false
        private var phase = 0f

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.parseColor("#00E5FF")
        }

        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f) * 0.88f

            corePaint.shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(
                    Color.parseColor("#E6FFFFFF"),
                    Color.parseColor(if (isActivePulse) "#FF7CF3FF" else "#CC00E5FF"),
                    Color.parseColor("#E6040811"),
                ),
                floatArrayOf(0.18f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius, corePaint)

            ringPaint.strokeWidth = if (isActivePulse) 7f else 4.5f
            ringPaint.color = Color.parseColor(if (isActivePulse) "#7CF3FF" else "#00E5FF")
            canvas.drawArc(
                cx - radius * 0.78f,
                cy - radius * 0.78f,
                cx + radius * 0.78f,
                cy + radius * 0.78f,
                phase,
                110f,
                false,
                ringPaint,
            )
            canvas.drawArc(
                cx - radius * 0.78f,
                cy - radius * 0.78f,
                cx + radius * 0.78f,
                cy + radius * 0.78f,
                phase + 180f,
                110f,
                false,
                ringPaint,
            )
        }
    }
}

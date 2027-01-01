package io.github.eslamasabry.oc.android.shizuku

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * A forced, top-most Android overlay for every command that is not admitted
 * directly by the checked read-only grammar or advanced-mode policy.
 *
 * Fail-closed: no overlay permission or creation failure resolves to deny.
 * Confirmation delay and timeout come from bounded user settings.
 */
internal object ShizukuSafetyOverlay {
    private var showing = false
    private var activeId: String? = null
    private var dismiss: (() -> Unit)? = null

    /** Everything one confirmation needs; grouped so the overlay entry point stays readable. */
    data class Request(
        val context: Context,
        val command: String,
        val decision: ShizukuCommandPolicy.Decision,
        val allowDelaySeconds: Int,
        val timeoutSeconds: Int,
        val operationId: String = "settings",
        val requestSource: String = "settings_test",
        val complete: (ShizukuConfirmationOutcome) -> Unit,
    )

    fun cancel(operationId: String) {
        Handler(Looper.getMainLooper()).post {
            if (activeId == operationId) dismiss?.invoke()
        }
    }

    fun confirm(request: Request) {
        // Always hop to main: WindowManager calls must be on the main thread.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { show(request) }
        } else {
            show(request)
        }
    }

    private fun show(request: Request) {
        val refusal = refusal(request)
        if (refusal != null) {
            request.complete(refusal)
            return
        }
        val context = request.context
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val main = Handler(Looper.getMainLooper())
        val chinese = context.resources.configuration.locales[0].language == "zh"
        val panel = ShizukuOverlayPanel.build(request, chinese)
        val startedAt = SystemClock.elapsedRealtime()
        val confirmation = confirmation(request, main, windowManager, panel.root)
        panel.deny.setOnClickListener { choose(request, confirmation, allowed = false, startedAt) }
        panel.allow.setOnClickListener { choose(request, confirmation, allowed = true, startedAt) }
        val countdown = Countdown(request, chinese, panel, confirmation, main, startedAt)
        val params = ShizukuOverlayPanel.layoutParams(context)
        try {
            showing = true
            activeId = request.operationId
            dismiss = { confirmation.finish(ShizukuConfirmationOutcome.CANCELLED) }
            windowManager.addView(panel.root, params)
            main.post(countdown)
            main.postDelayed(
                { confirmation.tick(elapsed(startedAt), Settings.canDrawOverlays(context)) },
                countdown.timeoutMs,
            )
        } catch (_: Exception) {
            confirmation.finish(ShizukuConfirmationOutcome.UNAVAILABLE)
        }
    }

    private fun refusal(request: Request): ShizukuConfirmationOutcome? {
        val context = request.context
        val delay = request.allowDelaySeconds
        val timeout = request.timeoutSeconds
        return when {
            showing -> ShizukuConfirmationOutcome.UNAVAILABLE
            !Settings.canDrawOverlays(context) -> ShizukuConfirmationOutcome.PERMISSION_MISSING
            delay !in 0..ShizukuOverlayPanel.ALLOW_DELAY_MAX_SECONDS -> ShizukuConfirmationOutcome.UNAVAILABLE
            timeout !in ShizukuOverlayPanel.TIMEOUT_MIN_SECONDS..ShizukuOverlayPanel.TIMEOUT_MAX_SECONDS ->
                ShizukuConfirmationOutcome.UNAVAILABLE
            timeout <= delay -> ShizukuConfirmationOutcome.UNAVAILABLE
            else -> null
        }
    }

    private fun confirmation(
        request: Request,
        main: Handler,
        windowManager: WindowManager,
        panel: LinearLayout,
    ): ShizukuConfirmation {
        val delayMs = request.allowDelaySeconds * ShizukuOverlayPanel.MS_PER_SECOND
        val timeoutMs = request.timeoutSeconds * ShizukuOverlayPanel.MS_PER_SECOND
        return ShizukuConfirmation(delayMs, timeoutMs) { outcome ->
            main.removeCallbacksAndMessages(null)
            platformCall { windowManager.removeView(panel) }
            showing = false
            activeId = null
            dismiss = null
            request.complete(outcome)
        }
    }

    private fun choose(request: Request, confirmation: ShizukuConfirmation, allowed: Boolean, startedAt: Long) {
        val context = request.context
        confirmation.choose(allowed, elapsed(startedAt), Settings.canDrawOverlays(context))
    }

    private fun elapsed(startedAt: Long): Long = SystemClock.elapsedRealtime() - startedAt

    /** The countdown label and the delayed enable of the allow button, one tick every [TICK_MS]. */
    private class Countdown(
        private val request: Request,
        private val chinese: Boolean,
        private val panel: ShizukuOverlayPanel.Panel,
        private val confirmation: ShizukuConfirmation,
        private val main: Handler,
        private val startedAt: Long,
    ) : Runnable {
        val delayMs: Long = request.allowDelaySeconds * ShizukuOverlayPanel.MS_PER_SECOND
        val timeoutMs: Long = request.timeoutSeconds * ShizukuOverlayPanel.MS_PER_SECOND

        override fun run() {
            val context = request.context
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            confirmation.tick(elapsed, Settings.canDrawOverlays(context))
            if (confirmation.isFinished) return
            val remaining = (delayMs - elapsed).coerceAtLeast(0)
            val secondsLeft =
                (timeoutMs - elapsed + ShizukuOverlayPanel.ROUNDING_MS) / ShizukuOverlayPanel.MS_PER_SECOND
            if (remaining > 0) {
                panel.countdown.text =
                    if (chinese) {
                        "允许按钮 ${remaining / ShizukuOverlayPanel.MS_PER_SECOND + 1} 秒后可用"
                    } else {
                        "Allow in ${remaining / ShizukuOverlayPanel.MS_PER_SECOND + 1}s"
                    }
            } else {
                panel.allow.isEnabled = true
                panel.allow.alpha = 1f
                panel.countdown.text =
                    if (chinese) {
                        "请仔细确认后选择（$secondsLeft 秒后拒绝）"
                    } else {
                        "Review and choose (deny in ${secondsLeft}s)"
                    }
            }
            main.postDelayed(this, ShizukuOverlayPanel.TICK_MS)
        }
    }
}

/** Fixed sizes, colours and panel assembly; the drawn-in-code panel has no resource table. */
internal object ShizukuOverlayPanel {
    const val ALLOW_DELAY_MAX_SECONDS = 60
    const val TIMEOUT_MIN_SECONDS = 10
    const val TIMEOUT_MAX_SECONDS = 120
    const val MS_PER_SECOND = 1_000L
    const val TICK_MS = 200L
    const val ROUNDING_MS = 999L

    const val WIDTH_FRACTION = 0.94
    const val HEIGHT_FRACTION = 0.62
    const val SHADOW_RADIUS = 8f
    const val PANEL_PADDING_H = 32
    const val PANEL_PADDING_V = 28
    const val PANEL_RADIUS = 28f
    const val PANEL_STROKE = 3
    const val TITLE_TEXT_SP = 22f
    const val META_TEXT_SP = 15f
    const val COMMAND_TEXT_SP = 14f
    const val COMMAND_PADDING_H = 20
    const val COMMAND_PADDING_V = 16
    const val COMMAND_RADIUS = 16f
    const val SCROLL_BOTTOM_PADDING = 12
    const val BUTTON_RADIUS = 14f
    const val BUTTON_GAP = 8
    const val BUTTONS_TOP_MARGIN = 12
    const val COUNTDOWN_TEXT_SP = 13f
    const val COUNTDOWN_TOP_MARGIN = 6
    const val BUTTON_WEIGHT_SUM = 2f
    const val DISABLED_ALPHA = 0.4f
    const val GREEN_BG = 0xFF126634
    const val GREEN_ACCENT = 0xFF28A05A
    const val BLUE_BG = 0xFF144696
    const val BLUE_ACCENT = 0xFF326EC8
    const val YELLOW_BG = 0xFFB48214
    const val YELLOW_ACCENT = 0xFFFFC83C
    const val RED_BG = 0xFF961923
    const val RED_ACCENT = 0xFFDC3C3C
    const val TITLE_SHADOW = 0xB4000000
    const val COMMAND_BACKGROUND = 0x3C000000L
    const val DENY_BACKGROUND = 0x50000000L

    class Panel(
        val root: LinearLayout,
        val allow: Button,
        val deny: Button,
        val countdown: TextView,
    )

    fun build(request: ShizukuSafetyOverlay.Request, chinese: Boolean): Panel {
        val context = request.context
        val (panelColor, accent, textColor) = ShizukuOverlayLabels.colorsFor(request.decision.risk)
        val panel = ShizukuOverlayViews.panelView(context, panelColor, accent)
        val body =
            ShizukuOverlayViews.bodyView(
                context,
                ShizukuOverlayViews.titleView(request, chinese, textColor),
                ShizukuOverlayViews.metaView(request, chinese, textColor),
                ShizukuOverlayViews.commandView(request, textColor),
            )
        val allowButton = ShizukuOverlayViews.allowButton(context, chinese, accent)
        val denyButton = ShizukuOverlayViews.denyButton(context, chinese, textColor)
        val buttons = ShizukuOverlayViews.buttonsView(context, allowButton, denyButton)
        val countdown = ShizukuOverlayViews.countdownView(context, textColor)
        assemble(panel, body, buttons, countdown, allowButton)
        return Panel(panel, allowButton, denyButton, countdown)
    }

    private fun assemble(
        panel: LinearLayout,
        body: ScrollView,
        buttons: LinearLayout,
        countdown: TextView,
        allowButton: Button,
    ) {
        panel.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(
            buttons,
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(panel.context, BUTTONS_TOP_MARGIN)
            },
        )
        panel.addView(
            countdown,
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(panel.context, COUNTDOWN_TOP_MARGIN)
            },
        )
        // The allow button starts untappable; the countdown enables it when the delay ends.
        allowButton.isEnabled = false
        allowButton.alpha = DISABLED_ALPHA
    }

    fun layoutParams(context: Context): WindowManager.LayoutParams {
        val metrics = context.resources.displayMetrics
        val layoutType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
            }
        return WindowManager.LayoutParams(
            (metrics.widthPixels * WIDTH_FRACTION).toInt(),
            (metrics.heightPixels * HEIGHT_FRACTION).toInt(),
            layoutType,
            WindowManager.LayoutParams.FLAG_SECURE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
    }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()
}

/** Individual views of the confirmation panel; the sizes and colours live in [ShizukuOverlayPanel]. */
internal object ShizukuOverlayViews {
    fun panelView(context: Context, panelColor: Int, accent: Int): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                ShizukuOverlayPanel.PANEL_PADDING_H,
                ShizukuOverlayPanel.PANEL_PADDING_V,
                ShizukuOverlayPanel.PANEL_PADDING_H,
                ShizukuOverlayPanel.PANEL_PADDING_V,
            )
            background =
                GradientDrawable().apply {
                    cornerRadius = ShizukuOverlayPanel.PANEL_RADIUS
                    setColor(panelColor)
                    setStroke(ShizukuOverlayPanel.PANEL_STROKE, accent)
                }
        }

    fun titleView(request: ShizukuSafetyOverlay.Request, chinese: Boolean, textColor: Int): TextView =
        TextView(request.context).apply {
            setTextColor(textColor)
            setShadowLayer(
                ShizukuOverlayPanel.SHADOW_RADIUS, 0f, 0f,
                ShizukuOverlayLabels.colorOf(ShizukuOverlayPanel.TITLE_SHADOW),
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ShizukuOverlayPanel.TITLE_TEXT_SP)
            text =
                if (request.requestSource == "opencode_tool") {
                    if (chinese) "⚠ 警告：Agent 请求执行 Android 指令" else "⚠ Warning: Agent requests Android command"
                } else {
                    if (chinese) "⚠ 警告：设置页请求测试 Android 指令" else "⚠ Warning: Settings requests Android test command"
                }
        }

    fun metaView(request: ShizukuSafetyOverlay.Request, chinese: Boolean, textColor: Int): TextView =
        TextView(request.context).apply {
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ShizukuOverlayPanel.META_TEXT_SP)
            val kindLabel = ShizukuOverlayLabels.kind(request.decision.kind, chinese)
            val riskLabel = ShizukuOverlayLabels.risk(request.decision.risk, chinese)
            text =
                if (chinese) {
                    "类型：$kindLabel\n风险等级：$riskLabel\n超时：${request.timeoutSeconds} 秒后自动拒绝"
                } else {
                    "Type: $kindLabel\nRisk: $riskLabel\nTimeout: auto-deny in ${request.timeoutSeconds}s"
                }
        }

    fun commandView(request: ShizukuSafetyOverlay.Request, textColor: Int): TextView =
        TextView(request.context).apply {
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ShizukuOverlayPanel.COMMAND_TEXT_SP)
            setPadding(
                ShizukuOverlayPanel.COMMAND_PADDING_H,
                ShizukuOverlayPanel.COMMAND_PADDING_V,
                ShizukuOverlayPanel.COMMAND_PADDING_H,
                ShizukuOverlayPanel.COMMAND_PADDING_V,
            )
            background =
                GradientDrawable().apply {
                    cornerRadius = ShizukuOverlayPanel.COMMAND_RADIUS
                    setColor(ShizukuOverlayLabels.colorOf(ShizukuOverlayPanel.COMMAND_BACKGROUND))
                }
            text = request.command
            setTextIsSelectable(true)
        }

    fun bodyView(context: Context, title: TextView, meta: TextView, command: TextView): ScrollView =
        ScrollView(context).apply {
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(title)
                    addView(meta)
                    addView(command)
                    setPadding(0, 0, 0, ShizukuOverlayPanel.SCROLL_BOTTOM_PADDING)
                },
            )
        }

    fun buttonsView(context: Context, allowButton: Button, denyButton: Button): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = ShizukuOverlayPanel.BUTTON_WEIGHT_SUM
            addView(
                denyButton,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(context, ShizukuOverlayPanel.BUTTON_GAP)
                },
            )
            addView(allowButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

    fun countdownView(context: Context, textColor: Int): TextView =
        TextView(context).apply {
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ShizukuOverlayPanel.COUNTDOWN_TEXT_SP)
            gravity = Gravity.CENTER
        }

    fun allowButton(context: Context, chinese: Boolean, accent: Int): Button =
        Button(context).apply {
            text = if (chinese) "仅允许本次执行" else "Allow once"
            setTextColor(Color.WHITE)
            background =
                GradientDrawable().apply {
                    cornerRadius = ShizukuOverlayPanel.BUTTON_RADIUS
                    setColor(accent)
                }
            filterTouchesWhenObscured = true
        }

    fun denyButton(context: Context, chinese: Boolean, textColor: Int): Button =
        Button(context).apply {
            text = if (chinese) "拒绝 / 关闭" else "Deny / close"
            setTextColor(textColor)
            background =
                GradientDrawable().apply {
                    cornerRadius = ShizukuOverlayPanel.BUTTON_RADIUS
                    setColor(ShizukuOverlayLabels.colorOf(ShizukuOverlayPanel.DENY_BACKGROUND))
                }
            filterTouchesWhenObscured = true
        }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()
}

/** The overlay's bilingual labels and risk colour palettes. */
internal object ShizukuOverlayLabels {
    private data class Labels(val chinese: String, val english: String)

    private val kinds =
        mapOf(
            "read_only" to Labels("只读 / 读取信息", "Read-only / information"),
            "sensitive_read" to Labels("读取敏感数据", "Read sensitive data"),
            "write_or_configuration" to Labels("写入 / 配置变更", "Write / configuration"),
            "low_impact" to Labels("低影响命令", "Low-impact command"),
            "delete_stop_or_remove" to Labels("删除 / 停用 / 卸载", "Delete / stop / remove"),
            "privilege_escalation_or_system" to Labels("提权 / 系统变更", "Privilege / system change"),
            "catastrophic_destructive_or_privilege" to
                Labels("极危险：破坏性 / 提权 / 关机", "Catastrophic: destructive / privilege / shutdown"),
        )

    fun kind(kind: String, chinese: Boolean): String {
        val labels = kinds[kind] ?: Labels("未识别指令", "Unrecognized command")
        return if (chinese) labels.chinese else labels.english
    }

    fun risk(risk: ShizukuCommandPolicy.Risk, chinese: Boolean): String {
        val label =
            when (risk) {
                ShizukuCommandPolicy.Risk.GREEN -> Labels("低风险", "Low")
                ShizukuCommandPolicy.Risk.BLUE -> Labels("未知风险", "Unknown")
                ShizukuCommandPolicy.Risk.YELLOW -> Labels("中风险", "Medium")
                ShizukuCommandPolicy.Risk.RED -> Labels("高风险", "High")
            }
        return if (chinese) label.chinese else label.english
    }

    fun colorsFor(risk: ShizukuCommandPolicy.Risk): Triple<Int, Int, Int> =
        when (risk) {
            ShizukuCommandPolicy.Risk.GREEN ->
                Triple(colorOf(ShizukuOverlayPanel.GREEN_BG), colorOf(ShizukuOverlayPanel.GREEN_ACCENT), Color.WHITE)
            ShizukuCommandPolicy.Risk.BLUE ->
                Triple(colorOf(ShizukuOverlayPanel.BLUE_BG), colorOf(ShizukuOverlayPanel.BLUE_ACCENT), Color.WHITE)
            ShizukuCommandPolicy.Risk.YELLOW ->
                Triple(colorOf(ShizukuOverlayPanel.YELLOW_BG), colorOf(ShizukuOverlayPanel.YELLOW_ACCENT), Color.WHITE)
            ShizukuCommandPolicy.Risk.RED ->
                Triple(colorOf(ShizukuOverlayPanel.RED_BG), colorOf(ShizukuOverlayPanel.RED_ACCENT), Color.WHITE)
        }

    fun colorOf(hex: Long): Int = hex.toInt()
}

package com.emptor.collect.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 基于已授权无障碍服务的顶部「随身核对微胶囊」（TYPE_ACCESSIBILITY_OVERLAY，零额外悬浮窗权限）。
 *
 * 仅在用户主动监听且处于目标购物应用时展示；点击右侧 × 可临时收起而不中断采集；
 * 返回交易有据、锁屏或停止监听时立即移除。任何 OEM 限制异常均静默捕获，不阻塞主采集流程。
 */
internal class ChecklistOverlayController(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? by lazy {
        runCatching { service.getSystemService(WindowManager::class.java) }.getOrNull()
    }
    private var rootView: LinearLayout? = null
    private var labelView: TextView? = null
    private var dismissedForRound = false
    private var currentSummary: String = ""
    private var currentCount: Int = 0

    fun resetRound() {
        dismissedForRound = false
        currentCount = 0
    }

    fun show(summary: String, capturedCount: Int) {
        currentSummary = summary.trim().take(28).ifBlank { "正在自动采集商品页面" }
        currentCount = capturedCount.coerceAtLeast(0)
        if (dismissedForRound) return
        handler.post { showOnMain() }
    }

    fun updateCount(capturedCount: Int) {
        currentCount = capturedCount.coerceAtLeast(0)
        if (dismissedForRound) return
        handler.post {
            labelView?.text = buildPillText()
        }
    }

    fun hide() {
        handler.post { hideOnMain() }
    }

    private fun buildPillText(): String =
        if (currentCount > 0) "核对：$currentSummary · 已采 $currentCount 页"
        else "核对：$currentSummary"

    private fun showOnMain() {
        if (dismissedForRound) return
        val wm = windowManager ?: return
        if (rootView != null) {
            labelView?.text = buildPillText()
            rootView?.visibility = View.VISIBLE
            return
        }
        runCatching {
            val pill = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(7), dp(8), dp(7))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(999).toFloat()
                    setColor(Color.parseColor("#E6141716"))
                    setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                }
                elevation = dp(6).toFloat()
            }

            val dot = View(service).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#4ADE80"))
                }
            }
            pill.addView(dot, LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                marginEnd = dp(7)
            })

            val tv = TextView(service).apply {
                text = buildPillText()
                setTextColor(Color.parseColor("#F5F7F6"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(280)
            }
            pill.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))

            val closeBtn = TextView(service).apply {
                text = "×"
                setTextColor(Color.parseColor("#B5BDB9"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(0), dp(4), dp(0))
                contentDescription = "收起核对提示"
                setOnClickListener {
                    dismissedForRound = true
                    hideOnMain()
                }
            }
            pill.addView(closeBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(42)
            }
            wm.addView(pill, params)
            rootView = pill
            labelView = tv
            android.util.Log.i("EmptorCap", "overlay shown: ${buildPillText()}")
        }.onFailure { err ->
            android.util.Log.w("EmptorCap", "overlay addView failed: ${err.javaClass.simpleName}: ${err.message}")
        }
    }

    private fun hideOnMain() {
        val view = rootView ?: return
        rootView = null
        labelView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            service.resources.displayMetrics,
        ).toInt()
}

package dev.homedroid

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Full-screen animated PiDroid pre-loading screen shown on cold launch.
 * Uses pure Android SDK animations + Canvas orbital glow matching the PiDroid emblem.
 *
 * Crash-safety notes:
 * - Uses the density-independent `R.drawable.pidroid_emblem` (384x384 nodpi PNG) so high-DPI
 *   phones never upscale a 1024x1024 JPEG into a 64+ MB bitmap.
 * - Caches all shaders per view size and guards `width <= 0 || height <= 0`.
 * - Guarantees [onDone] runs exactly once via animation end/cancel, failsafe timeout, or tap-to-skip.
 */
object PreloaderOverlay {
    private const val TAG = "PiDroidPreload"
    private const val BG_NAVY = 0xFF0D182A.toInt()
    private const val BG_DEEP = 0xFF08111F.toInt()
    private const val EMERALD = 0xFF2CE5B5.toInt()
    private const val CYAN = 0xFF38BDF8.toInt()
    private const val INK = 0xFFF0F6FC.toInt()
    private const val INK_SOFT = 0xFF94A3B8.toInt()

    fun attach(root: ViewGroup, durationMs: Long = 1450L, onDone: () -> Unit): View {
        val ctx = root.context
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(0.5f)
        fun dp(v: Int) = (v * density).toInt()
        fun dpf(v: Float) = v * density

        val container = FrameLayout(ctx).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(BG_NAVY, BG_DEEP, BG_NAVY),
            )
            isClickable = true
            isFocusable = true
            elevation = dpf(32f)
            contentDescription = ctx.getString(R.string.app_name)
        }

        val ringView = OrbitalRingView(ctx)
        container.addView(ringView, FrameLayout.LayoutParams(-1, -1))

        val center = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val emblemBox = FrameLayout(ctx).apply {
            val size = dp(128)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(BG_NAVY)
                cornerRadius = dpf(30f)
                setStroke(dp(2).coerceAtLeast(1), 0x442CE5B5)
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            elevation = dpf(14f)
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
        val logo = ImageView(ctx).apply {
            runCatching { setImageResource(R.drawable.pidroid_emblem) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = ctx.getString(R.string.app_name)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (view.width > 0 && view.height > 0) {
                        outline.setRoundRect(0, 0, view.width, view.height, dpf(26f))
                    }
                }
            }
            clipToOutline = true
        }
        emblemBox.addView(logo, FrameLayout.LayoutParams(-1, -1))
        center.addView(emblemBox)

        val wordmark = TextView(ctx).apply {
            textSize = 34f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = -0.02f
            gravity = Gravity.CENTER
            text = SpannableStringBuilder("PiDroid").apply {
                setSpan(ForegroundColorSpan(EMERALD), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(INK), 2, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24) }
        }
        center.addView(wordmark)

        val tagline = TextView(ctx).apply {
            textSize = 14f
            setTextColor(INK_SOFT)
            gravity = Gravity.CENTER
            text = ctx.getString(R.string.preload_tagline)
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) }
        }
        center.addView(tagline)

        val progressTrack = ProgressPulseView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(168), dp(6)).apply { topMargin = dp(28) }
        }
        center.addView(progressTrack)

        val status = TextView(ctx).apply {
            textSize = 12f
            setTextColor(EMERALD)
            letterSpacing = 0.04f
            gravity = Gravity.CENTER
            text = ctx.getString(R.string.preload_status)
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) }
        }
        center.addView(status)

        container.addView(center, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(container, FrameLayout.LayoutParams(-1, -1))

        val handler = Handler(Looper.getMainLooper())
        var dismissed = false
        var finished = false
        lateinit var failsafe: Runnable
        lateinit var dismiss: Runnable

        fun complete() {
            if (finished) return
            finished = true
            handler.removeCallbacks(dismiss)
            handler.removeCallbacks(failsafe)
            ringView.stop()
            progressTrack.stop()
            runCatching { (container.parent as? ViewGroup)?.removeView(container) }
            runCatching { onDone() }.onFailure { Log.e(TAG, "Preloader onDone failed", it) }
        }

        val animated = runCatching { Motion.enabled() }.getOrDefault(false)
        if (animated) {
            emblemBox.scaleX = 0.68f
            emblemBox.scaleY = 0.68f
            emblemBox.alpha = 0f
            wordmark.alpha = 0f
            wordmark.translationY = dpf(14f)
            tagline.alpha = 0f
            tagline.translationY = dpf(10f)
            progressTrack.alpha = 0f
            status.alpha = 0f

            emblemBox.animate()
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(520)
                .setInterpolator(OvershootInterpolator(1.3f))
                .start()
            wordmark.animate()
                .alpha(1f).translationY(0f)
                .setStartDelay(160).setDuration(380)
                .setInterpolator(DecelerateInterpolator())
                .start()
            tagline.animate()
                .alpha(1f).translationY(0f)
                .setStartDelay(260).setDuration(360)
                .setInterpolator(DecelerateInterpolator())
                .start()
            progressTrack.animate()
                .alpha(1f).setStartDelay(320).setDuration(320).start()
            status.animate()
                .alpha(1f).setStartDelay(360).setDuration(320).start()

            ringView.start()
            progressTrack.start()
        }

        failsafe = Runnable { complete() }
        dismiss = Runnable {
            if (dismissed || finished) return@Runnable
            dismissed = true
            ringView.stop()
            progressTrack.stop()
            if (!animated) {
                complete()
                return@Runnable
            }
            handler.postDelayed(failsafe, 650L)
            container.animate()
                .alpha(0f)
                .scaleX(1.04f)
                .scaleY(1.04f)
                .setDuration(320)
                .setInterpolator(DecelerateInterpolator())
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = complete()
                    override fun onAnimationCancel(animation: Animator) = complete()
                }).start()
        }

        // Allow impatient users to tap the preloader to jump straight in.
        container.setOnClickListener {
            handler.removeCallbacks(dismiss)
            dismiss.run()
        }

        handler.postDelayed(dismiss, if (animated) durationMs else 200L)
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                handler.removeCallbacks(dismiss)
                handler.removeCallbacks(failsafe)
                ringView.stop()
                progressTrack.stop()
            }
        })
        return container
    }

    /** Subtle ambient glow + rotating emerald-cyan orbital ring behind the PiDroid emblem. */
    private class OrbitalRingView(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density.coerceAtLeast(0.5f)
        private var angle = 0f
        private var pulse = 0f
        private var cachedW = -1
        private var cachedH = -1
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * d
            color = 0x2238BDF8
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4f * d
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN }
        private val rect = RectF()
        private var spin: ValueAnimator? = null
        private var breathe: ValueAnimator? = null

        fun start() {
            stop()
            spin = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 1700L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { angle = it.animatedValue as Float; invalidate() }
                start()
            }
            breathe = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1200L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        fun stop() {
            spin?.cancel(); spin = null
            breathe?.cancel(); breathe = null
        }

        private fun ensureShaders(w: Int, h: Int) {
            if (w == cachedW && h == cachedH) return
            cachedW = w
            cachedH = h
            val cx = w / 2f
            val cy = h / 2f - 54f * d
            val glowRadius = (138f * d).coerceAtLeast(1f)
            glowPaint.shader = RadialGradient(
                cx, cy, glowRadius,
                intArrayOf(0x402CE5B5, 0x2038BDF8, Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            arcPaint.shader = SweepGradient(
                cx, cy,
                intArrayOf(Color.TRANSPARENT, EMERALD, CYAN, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 0.78f, 1f),
            )
        }

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) return
            ensureShaders(width, height)
            val cx = width / 2f
            val cy = height / 2f - 54f * d
            val glowScale = 0.92f + pulse * 0.18f
            canvas.save()
            canvas.scale(glowScale, glowScale, cx, cy)
            canvas.drawCircle(cx, cy, 138f * d, glowPaint)
            canvas.restore()

            val r = 86f * d
            canvas.drawCircle(cx, cy, r, trackPaint)
            rect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.save()
            canvas.rotate(angle, cx, cy)
            canvas.drawArc(rect, 0f, 220f, false, arcPaint)
            val rad = Math.toRadians(220.0)
            canvas.drawCircle(
                (cx + r * Math.cos(rad)).toFloat(),
                (cy + r * Math.sin(rad)).toFloat(),
                4.5f * d,
                dotPaint,
            )
            canvas.restore()
        }
    }

    /** Sleek indeterminate emerald-to-cyan sliding progress bar. */
    private class ProgressPulseView(ctx: Context) : View(ctx) {
        private var pos = 0f
        private var cachedW = 0f
        private var barShader: LinearGradient? = null
        private val shaderMatrix = Matrix()
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A2842.toInt() }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var anim: ValueAnimator? = null

        fun start() {
            stop()
            anim = ValueAnimator.ofFloat(-0.45f, 1.05f).apply {
                duration = 1150L
                repeatCount = ValueAnimator.INFINITE
                interpolator = DecelerateInterpolator()
                addUpdateListener { pos = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        fun stop() { anim?.cancel(); anim = null }

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val w = width.toFloat()
            if (w <= 0f || h <= 0f) return
            val r = h / 2f
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, trackPaint)
            val segW = (w * 0.44f).coerceAtLeast(1f)
            if (barShader == null || cachedW != w) {
                cachedW = w
                barShader = LinearGradient(0f, 0f, segW, 0f, EMERALD, CYAN, Shader.TileMode.CLAMP)
                barPaint.shader = barShader
            }
            val x0 = pos * w
            shaderMatrix.setTranslate(x0, 0f)
            barShader?.setLocalMatrix(shaderMatrix)
            rect.set(x0.coerceAtLeast(0f), 0f, (x0 + segW).coerceAtMost(w), h)
            if (rect.right > rect.left) canvas.drawRoundRect(rect, r, r, barPaint)
        }
    }
}

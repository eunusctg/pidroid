package dev.homedroid

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * First-run animated onboarding tutorial with a Skip button, followed by a
 * temperature safety warning and interactive permission requests (background
 * activity, camera & microphone, files & storage, and notifications).
 */
class OnboardingActivity : Activity() {
    companion object {
        const val EXTRA_SKIP_TO_PERMISSIONS = "skip_to_permissions"
        const val EXTRA_SKIP_PRELOAD = "skip_preload"
        const val EXTRA_SHOW_PRELOAD = "show_preload"

        private const val REQ_CAMERA_MIC = 101
        private const val REQ_NOTIFICATIONS = 102
        private const val REQ_STORAGE_LEGACY = 103

        private const val BG_NAVY = 0xFF0D182A.toInt()
        private const val BG_DEEP = 0xFF08111F.toInt()
        private const val CARD_BG = 0xFF111E33.toInt()
        private const val CARD_STROKE = 0xFF213554.toInt()
        private const val WARN_BG = 0xFF2B2111.toInt()
        private const val WARN_STROKE = 0xFFF59E0B.toInt()
        private const val WARN_TEXT = 0xFFFCD34D.toInt()
        private const val EMERALD = 0xFF2CE5B5.toInt()
        private const val EMERALD_DARK = 0xFF05221B.toInt()
        private const val EMERALD_SOFT = 0x262CE5B5
        private const val CYAN = 0xFF38BDF8.toInt()
        private const val INK = 0xFFF0F6FC.toInt()
        private const val INK_SOFT = 0xFF94A3B8.toInt()

        fun open(ctx: Context, skipToPermissions: Boolean = false, showPreload: Boolean = false) {
            runCatching {
                ctx.startActivity(Intent(ctx, OnboardingActivity::class.java).apply {
                    putExtra(EXTRA_SKIP_TO_PERMISSIONS, skipToPermissions)
                    putExtra(EXTRA_SHOW_PRELOAD, showPreload)
                })
            }.onFailure {
                android.util.Log.e("PiDroid", "Failed to open OnboardingActivity", it)
            }
        }
    }

    private data class Slide(
        val artKind: Int,
        val badge: String,
        val title: String,
        val body: String,
    )

    private data class PermCard(
        val view: LinearLayout,
        val statusPill: TextView,
        val statusBg: GradientDrawable,
        val actionBtn: TextView,
    )

    private lateinit var cfg: Config
    private lateinit var slides: List<Slide>
    private lateinit var rootFrame: FrameLayout
    private lateinit var tutorialWrap: LinearLayout
    private lateinit var permissionsWrap: LinearLayout
    private lateinit var slideStage: FrameLayout
    private lateinit var dotsRow: LinearLayout
    private lateinit var nextBtn: TextView
    private lateinit var backBtn: TextView
    private lateinit var skipBtn: TextView

    private lateinit var batteryCard: PermCard
    private lateinit var cameraCard: PermCard
    private lateinit var filesCard: PermCard
    private var notifCard: PermCard? = null

    private var currentSlide = 0
    private var showingPermissions = false
    private var currentArt: SlideArtView? = null
    private var downX = 0f

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density

    private fun shape(bg: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f) = GradientDrawable().apply {
        setColor(bg)
        cornerRadius = dpf(radiusDp)
        if (stroke != null) setStroke(dpf(strokeDp).toInt().coerceAtLeast(1), stroke)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, Config(newBase).language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppThemeDark)
        super.onCreate(savedInstanceState)
        cfg = Config(this)

        slides = listOf(
            Slide(0, getString(R.string.onboarding_s1_badge), getString(R.string.onboarding_s1_title), getString(R.string.onboarding_s1_body)),
            Slide(1, getString(R.string.onboarding_s2_badge), getString(R.string.onboarding_s2_title), getString(R.string.onboarding_s2_body)),
            Slide(2, getString(R.string.onboarding_s3_badge), getString(R.string.onboarding_s3_title), getString(R.string.onboarding_s3_body)),
            Slide(3, getString(R.string.onboarding_s4_badge), getString(R.string.onboarding_s4_title), getString(R.string.onboarding_s4_body)),
        )

        rootFrame = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(BG_NAVY, BG_DEEP, BG_NAVY),
            )
        }
        tutorialWrap = buildTutorialView()
        permissionsWrap = buildPermissionsView()
        rootFrame.addView(tutorialWrap, FrameLayout.LayoutParams(-1, -1))
        rootFrame.addView(permissionsWrap, FrameLayout.LayoutParams(-1, -1))
        setContentView(rootFrame)

        // Apply system bar styling only after setContentView installs the decor view.
        runCatching {
            window.decorView
            @Suppress("DEPRECATION")
            window.statusBarColor = BG_NAVY
            @Suppress("DEPRECATION")
            window.navigationBarColor = BG_NAVY
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.setSystemBarsAppearance(
                    0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                )
            }
        }

        if (savedInstanceState != null) {
            currentSlide = savedInstanceState.getInt("slide", 0).coerceIn(0, slides.lastIndex)
            showingPermissions = savedInstanceState.getBoolean("perms", false)
        } else if (intent.getBooleanExtra(EXTRA_SKIP_TO_PERMISSIONS, false)) {
            showingPermissions = true
        }

        if (showingPermissions) showPermissions(animate = false) else showSlide(currentSlide, direction = 0)

        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_SHOW_PRELOAD, false)) {
            runCatching {
                PreloaderOverlay.attach(rootFrame, durationMs = 1300L) {}
            }.onFailure {
                android.util.Log.e("PiDroid", "PreloaderOverlay failed on onboarding", it)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("slide", currentSlide)
        outState.putBoolean("perms", showingPermissions)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    override fun onDestroy() {
        currentArt?.stop()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            showingPermissions -> showTutorialFromPermissions()
            currentSlide > 0 -> showSlide(currentSlide - 1, direction = -1)
            else -> super.onBackPressed()
        }
    }

    private fun buildTutorialView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(14), dp(20), dp(20))
        fitsSystemWindows = true

        // Top bar: PiDroid mini logo + Skip button
        val topBar = LinearLayout(this@OnboardingActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(52))
        }
        val miniLogoFrame = FrameLayout(this@OnboardingActivity).apply {
            background = shape(BG_NAVY, 10f, CARD_STROKE, 1f)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        val miniLogo = ImageView(this@OnboardingActivity).apply {
            runCatching { setImageResource(R.drawable.pidroid_emblem) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = getString(R.string.app_name)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    if (v.width > 0 && v.height > 0) o.setRoundRect(0, 0, v.width, v.height, dpf(8f))
                }
            }
            clipToOutline = true
        }
        miniLogoFrame.addView(miniLogo, FrameLayout.LayoutParams(-1, -1))
        topBar.addView(miniLogoFrame)
        topBar.addView(TextView(this@OnboardingActivity).apply {
            textSize = 18f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            text = SpannableStringBuilder("PiDroid").apply {
                setSpan(ForegroundColorSpan(EMERALD), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(INK), 2, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) }
        })
        skipBtn = TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_skip)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(INK_SOFT)
            gravity = Gravity.CENTER
            minWidth = dp(56)
            minHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = shape(0x16FFFFFF, 24f)
            contentDescription = getString(R.string.onboarding_skip)
            setOnClickListener { showPermissions(animate = true) }
        }
        topBar.addView(skipBtn)
        addView(topBar)

        // Slide stage (supports horizontal swipe!)
        slideStage = FrameLayout(this@OnboardingActivity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = e.x; true }
                    MotionEvent.ACTION_UP -> {
                        val dx = e.x - downX
                        if (abs(dx) > dp(52)) {
                            if (dx < 0) advanceSlide() else if (currentSlide > 0) showSlide(currentSlide - 1, direction = -1)
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        addView(slideStage)

        // Progress dots
        dotsRow = LinearLayout(this@OnboardingActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, dp(24)).apply { bottomMargin = dp(14) }
        }
        addView(dotsRow)

        // Bottom controls
        val bottom = LinearLayout(this@OnboardingActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(56))
        }
        backBtn = TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_back)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(INK_SOFT)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(18), 0, dp(18), 0)
            background = shape(CARD_BG, 28f, CARD_STROKE)
            layoutParams = LinearLayout.LayoutParams(-2, dp(52)).apply { marginEnd = dp(12) }
            setOnClickListener { if (currentSlide > 0) showSlide(currentSlide - 1, direction = -1) }
        }
        nextBtn = TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_next)
            textSize = 16f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(EMERALD_DARK)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(EMERALD, CYAN),
            ).apply { cornerRadius = dpf(28f) }
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
            setOnClickListener { advanceSlide() }
        }
        bottom.addView(backBtn)
        bottom.addView(nextBtn)
        addView(bottom)
    }

    private fun advanceSlide() {
        if (currentSlide < slides.lastIndex) showSlide(currentSlide + 1, direction = 1)
        else showPermissions(animate = true)
    }

    private fun showSlide(index: Int, direction: Int) {
        showingPermissions = false
        permissionsWrap.visibility = View.GONE
        tutorialWrap.visibility = View.VISIBLE
        currentSlide = index
        val slide = slides[index]

        currentArt?.stop()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val artFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(260)).apply { bottomMargin = dp(20) }
        }
        val art = SlideArtView(this, slide.artKind)
        artFrame.addView(art, FrameLayout.LayoutParams(-1, -1))
        if (slide.artKind == 0) {
            val emblemFrame = FrameLayout(this).apply {
                background = shape(BG_NAVY, 30f, 0x382CE5B5, 1.5f)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                elevation = dpf(10f)
            }
            val emblem = ImageView(this).apply {
                runCatching { setImageResource(R.drawable.pidroid_emblem) }
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = getString(R.string.app_name)
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) {
                        if (v.width > 0 && v.height > 0) o.setRoundRect(0, 0, v.width, v.height, dpf(26f))
                    }
                }
                clipToOutline = true
            }
            emblemFrame.addView(emblem, FrameLayout.LayoutParams(-1, -1))
            artFrame.addView(emblemFrame, FrameLayout.LayoutParams(dp(124), dp(124), Gravity.CENTER))
        }
        currentArt = art
        card.addView(artFrame)

        val badge = TextView(this).apply {
            text = slide.badge.uppercase()
            textSize = 11f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(if (slide.artKind == 3) WARN_TEXT else EMERALD)
            background = shape(if (slide.artKind == 3) WARN_BG else EMERALD_SOFT, 16f, if (slide.artKind == 3) WARN_STROKE else null)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        card.addView(badge)

        card.addView(TextView(this).apply {
            text = slide.title
            textSize = 27f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(INK)
            gravity = Gravity.CENTER
            setLineSpacing(dpf(2f), 1.08f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) }
        })

        card.addView(TextView(this).apply {
            text = slide.body
            textSize = 15.5f
            setTextColor(INK_SOFT)
            gravity = Gravity.CENTER
            setLineSpacing(dpf(3f), 1.18f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(12)
                marginStart = dp(8)
                marginEnd = dp(8)
            }
        })

        slideStage.removeAllViews()
        slideStage.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

        if (Motion.enabled()) {
            art.start()
            val offset = dpf(48f) * (if (direction == 0) 0f else direction.toFloat())
            card.alpha = 0f
            card.translationX = offset
            card.scaleX = 0.96f
            card.scaleY = 0.96f
            card.animate()
                .alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                .setDuration(360)
                .setInterpolator(DecelerateInterpolator(1.8f))
                .start()
        }

        // Rebuild dots
        dotsRow.removeAllViews()
        for (i in slides.indices) {
            val active = i == index
            val dot = View(this).apply {
                background = shape(if (active) EMERALD else 0xFF283A5A.toInt(), 8f)
                layoutParams = LinearLayout.LayoutParams(dp(if (active) 28 else 8), dp(8)).apply {
                    marginStart = dp(4); marginEnd = dp(4)
                }
            }
            dotsRow.addView(dot)
        }

        backBtn.visibility = if (index == 0) View.GONE else View.VISIBLE
        nextBtn.text = if (index == slides.lastIndex) getString(R.string.onboarding_continue_permissions) else getString(R.string.onboarding_next)
    }

    private fun showTutorialFromPermissions() {
        showSlide(slides.lastIndex, direction = -1)
    }

    private fun showPermissions(animate: Boolean) {
        showingPermissions = true
        currentArt?.stop()
        tutorialWrap.visibility = View.GONE
        permissionsWrap.visibility = View.VISIBLE
        refreshPermissionStates()
        if (animate && Motion.enabled()) {
            permissionsWrap.alpha = 0f
            permissionsWrap.translationY = dpf(24f)
            permissionsWrap.animate().alpha(1f).translationY(0f).setDuration(340).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private fun buildPermissionsView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        fitsSystemWindows = true
        setPadding(dp(20), dp(16), dp(20), dp(20))

        val scroll = ScrollView(this@OnboardingActivity).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val list = LinearLayout(this@OnboardingActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }

        val headerBadge = TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_perms_badge).uppercase()
            textSize = 11f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(EMERALD)
            background = shape(EMERALD_SOFT, 16f)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        }
        list.addView(headerBadge)

        list.addView(TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_perms_title)
            textSize = 26f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(INK)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        })

        list.addView(TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_perms_body)
            textSize = 14.5f
            setTextColor(INK_SOFT)
            setLineSpacing(dpf(2f), 1.15f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(18) }
        })

        // Temperature / Heat safety warning card
        val warmCard = LinearLayout(this@OnboardingActivity).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(WARN_BG, 18f, WARN_STROKE, 1.3f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) }
        }
        warmCard.addView(TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_warm_title)
            textSize = 15.5f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(WARN_TEXT)
        })
        warmCard.addView(TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_warm_body)
            textSize = 13.5f
            setTextColor(0xFFFDE68A.toInt())
            setLineSpacing(dpf(2f), 1.15f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        })
        list.addView(warmCard)

        batteryCard = makePermCard(
            title = getString(R.string.onboarding_perm_bg_title),
            body = getString(R.string.onboarding_perm_bg_body),
            onAllow = { requestBackgroundPermission() },
        )
        list.addView(batteryCard.view)

        cameraCard = makePermCard(
            title = getString(R.string.onboarding_perm_camera_title),
            body = getString(R.string.onboarding_perm_camera_body),
            onAllow = { requestCameraMicPermission() },
        )
        list.addView(cameraCard.view)

        filesCard = makePermCard(
            title = getString(R.string.onboarding_perm_files_title),
            body = getString(R.string.onboarding_perm_files_body),
            onAllow = { requestFilesPermission() },
        )
        list.addView(filesCard.view)

        if (Build.VERSION.SDK_INT >= 33) {
            notifCard = makePermCard(
                title = getString(R.string.onboarding_perm_notif_title),
                body = getString(R.string.onboarding_perm_notif_body),
                onAllow = {
                    runCatching { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS) }
                },
            )
            list.addView(notifCard!!.view)
        }

        scroll.addView(list)
        addView(scroll)

        // Start button (always enabled so users can proceed even if optional permissions are skipped)
        val startBtn = TextView(this@OnboardingActivity).apply {
            text = getString(R.string.onboarding_start_app)
            textSize = 16.5f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(EMERALD_DARK)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(EMERALD, CYAN),
            ).apply { cornerRadius = dpf(28f) }
            layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(12) }
            setOnClickListener { finishOnboarding() }
        }
        addView(startBtn)
    }

    private fun makePermCard(title: String, body: String, onAllow: () -> Unit): PermCard {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(CARD_BG, 18f, CARD_STROKE)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = title
            textSize = 15.5f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(INK)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
        })
        val pillBg = shape(0x1EFFFFFF, 14f)
        val pill = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            background = pillBg
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        top.addView(pill)
        box.addView(top)

        box.addView(TextView(this).apply {
            text = body
            textSize = 13.5f
            setTextColor(INK_SOFT)
            setLineSpacing(dpf(2f), 1.14f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        })

        val btn = TextView(this).apply {
            text = getString(R.string.onboarding_allow)
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(EMERALD)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            background = shape(EMERALD_SOFT, 14f, EMERALD)
            layoutParams = LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) }
            setOnClickListener { onAllow() }
        }
        box.addView(btn)
        return PermCard(box, pill, pillBg, btn)
    }

    private fun refreshPermissionStates() {
        if (!::batteryCard.isInitialized) return
        val pm = getSystemService(PowerManager::class.java)
        val bgOk = pm?.isIgnoringBatteryOptimizations(packageName) == true
        updatePermCard(batteryCard, bgOk)

        val camOk = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        updatePermCard(cameraCard, camOk)

        val filesOk = Storage.hasAccess(this)
        updatePermCard(filesCard, filesOk)

        notifCard?.let {
            val notifOk = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            updatePermCard(it, notifOk)
        }
    }

    private fun updatePermCard(card: PermCard, granted: Boolean) {
        if (granted) {
            card.statusPill.text = getString(R.string.onboarding_granted)
            card.statusPill.setTextColor(EMERALD)
            card.statusBg.setColor(EMERALD_SOFT)
            card.actionBtn.visibility = View.GONE
        } else {
            card.statusPill.text = getString(R.string.onboarding_recommended)
            card.statusPill.setTextColor(INK_SOFT)
            card.statusBg.setColor(0x1EFFFFFF)
            card.actionBtn.visibility = View.VISIBLE
        }
    }

    private fun requestBackgroundPermission() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            runCatching { startActivity(BackgroundHelper.appDetailsIntent(this)) }
        }
    }

    private fun requestCameraMicPermission() {
        runCatching {
            requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), REQ_CAMERA_MIC)
        }
    }

    private fun requestFilesPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Storage.requestAccess(this)
            } else {
                requestPermissions(
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    REQ_STORAGE_LEGACY,
                )
            }
        } catch (_: Exception) {
            runCatching { startActivity(BackgroundHelper.appDetailsIntent(this)) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissionStates()
    }

    private fun finishOnboarding() {
        cfg.onboardingDone = true
        val i = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_SKIP_PRELOAD, true)
        }
        runCatching { startActivity(i) }
        finish()
    }

    /** Custom live animated Canvas illustrations for each onboarding slide. */
    private class SlideArtView(ctx: Context, private val kind: Int) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density.coerceAtLeast(0.5f)
        private var phase = 0f
        private var anim: ValueAnimator? = null
        private var cachedW = -1
        private var cachedH = -1
        private var glowShader: RadialGradient? = null
        private var mercuryShader: LinearGradient? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = 13f * d
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()
        private val path = Path()

        fun start() {
            anim?.cancel()
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2800L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        fun stop() { anim?.cancel(); anim = null }

        private fun ensureShaders(cx: Float, cy: Float) {
            if (width == cachedW && height == cachedH) return
            cachedW = width
            cachedH = height
            val glowColor = if (kind == 3) 0x38F59E0B else 0x382CE5B5
            glowShader = RadialGradient(cx, cy, (120f * d).coerceAtLeast(1f), intArrayOf(glowColor, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            mercuryShader = LinearGradient(cx, cy + 32f * d, cx, cy - 50f * d, WARN_STROKE, 0xFFEF4444.toInt(), Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) return
            val cx = width / 2f
            val cy = height / 2f
            ensureShaders(cx, cy)
            paint.shader = glowShader
            canvas.drawCircle(cx, cy, 120f * d, paint)
            paint.shader = null

            when (kind) {
                0 -> {
                    // Pulsing signal rings + orbiting dots around the center PiDroid emblem
                    for (i in 0..2) {
                        val p = (phase + i * 0.33f) % 1f
                        stroke.color = Color.argb(((1f - p) * 140).toInt(), 44, 229, 181)
                        stroke.strokeWidth = 2.2f * d
                        canvas.drawCircle(cx, cy, (60f + p * 66f) * d, stroke)
                    }
                    val orbR = 92f * d
                    for (i in 0..2) {
                        val a = (phase * 2.0 * Math.PI) + i * (2.0 * Math.PI / 3.0)
                        paint.color = if (i % 2 == 0) EMERALD else CYAN
                        canvas.drawCircle((cx + orbR * cos(a)).toFloat(), (cy + orbR * sin(a)).toFloat(), 5.5f * d, paint)
                    }
                }
                1 -> {
                    // Floating animated self-hosted app tiles grid
                    val labels = listOf("Web", "LiveKit", "Matrix", "S3", "DB", "AI")
                    val colors = listOf(EMERALD, CYAN, 0xFFA78BFA.toInt(), 0xFFF59E0B.toInt(), 0xFF34D399.toInt(), 0xFFF472B6.toInt())
                    val cols = 3
                    val cw = 78f * d
                    val ch = 64f * d
                    val gap = 14f * d
                    val startX = cx - (cols * cw + (cols - 1) * gap) / 2f
                    val startY = cy - (2 * ch + gap) / 2f
                    for (i in labels.indices) {
                        val r = i / cols
                        val c = i % cols
                        val bob = sin((phase * 2 * Math.PI + i * 0.9)).toFloat() * 7f * d
                        val x = startX + c * (cw + gap)
                        val y = startY + r * (ch + gap) + bob
                        rect.set(x, y, x + cw, y + ch)
                        paint.color = CARD_BG
                        canvas.drawRoundRect(rect, 16f * d, 16f * d, paint)
                        stroke.color = colors[i]
                        stroke.strokeWidth = 2f * d
                        canvas.drawRoundRect(rect, 16f * d, 16f * d, stroke)
                        paint.color = colors[i]
                        canvas.drawCircle(x + cw / 2f, y + 22f * d, 7f * d, paint)
                        canvas.drawText(labels[i], x + cw / 2f, y + 48f * d, labelPaint)
                    }
                }
                2 -> {
                    // Animated secure tunnel arcs between Phone, Relay, and Laptop
                    val leftX = cx - 96f * d
                    val rightX = cx + 96f * d
                    stroke.color = 0x5538BDF8
                    stroke.strokeWidth = 3f * d
                    path.reset()
                    path.moveTo(leftX, cy)
                    path.quadTo(cx, cy - 72f * d, rightX, cy)
                    canvas.drawPath(path, stroke)
                    path.reset()
                    path.moveTo(leftX, cy)
                    path.quadTo(cx, cy + 72f * d, rightX, cy)
                    stroke.color = 0x552CE5B5
                    canvas.drawPath(path, stroke)

                    // Moving encrypted packet dots
                    fun quad(t: Float, yOff: Float): Pair<Float, Float> {
                        val mt = 1f - t
                        val px = mt * mt * leftX + 2 * mt * t * cx + t * t * rightX
                        val py = mt * mt * cy + 2 * mt * t * (cy + yOff) + t * t * cy
                        return px to py
                    }
                    val (tx1, ty1) = quad(phase, -72f * d)
                    paint.color = CYAN
                    canvas.drawCircle(tx1, ty1, 6f * d, paint)
                    val (tx2, ty2) = quad((1f - phase), 72f * d)
                    paint.color = EMERALD
                    canvas.drawCircle(tx2, ty2, 6f * d, paint)

                    // Left phone node
                    rect.set(leftX - 24f * d, cy - 36f * d, leftX + 24f * d, cy + 36f * d)
                    paint.color = CARD_BG; canvas.drawRoundRect(rect, 12f * d, 12f * d, paint)
                    stroke.color = EMERALD; stroke.strokeWidth = 2.6f * d; canvas.drawRoundRect(rect, 12f * d, 12f * d, stroke)

                    // Right laptop node
                    rect.set(rightX - 30f * d, cy - 24f * d, rightX + 30f * d, cy + 16f * d)
                    paint.color = CARD_BG; canvas.drawRoundRect(rect, 8f * d, 8f * d, paint)
                    stroke.color = CYAN; stroke.strokeWidth = 2.6f * d; canvas.drawRoundRect(rect, 8f * d, 8f * d, stroke)
                    paint.color = CYAN
                    canvas.drawRoundRect(rightX - 38f * d, cy + 20f * d, rightX + 38f * d, cy + 26f * d, 3f * d, 3f * d, paint)

                    // Center lock dot
                    paint.color = EMERALD_SOFT; canvas.drawCircle(cx, cy, 24f * d, paint)
                    paint.color = EMERALD; canvas.drawCircle(cx, cy, 10f * d, paint)
                }
                else -> {
                    // Animated thermometer & warm airflow arcs
                    for (i in 0..2) {
                        val p = (phase + i * 0.33f) % 1f
                        stroke.color = Color.argb(((1f - p) * 165).toInt(), 245, 158, 11)
                        stroke.strokeWidth = 2.6f * d
                        canvas.drawCircle(cx, cy, (48f + p * 66f) * d, stroke)
                    }
                    // Thermometer body
                    rect.set(cx - 14f * d, cy - 58f * d, cx + 14f * d, cy + 24f * d)
                    paint.color = CARD_BG
                    canvas.drawRoundRect(rect, 14f * d, 14f * d, paint)
                    stroke.color = WARN_STROKE
                    stroke.strokeWidth = 3f * d
                    canvas.drawRoundRect(rect, 14f * d, 14f * d, stroke)
                    // Bulb
                    paint.color = CARD_BG; canvas.drawCircle(cx, cy + 32f * d, 24f * d, paint)
                    canvas.drawCircle(cx, cy + 32f * d, 24f * d, stroke)
                    // Pulsing mercury fill
                    val fillH = (32f + sin(phase * 2 * Math.PI).toFloat() * 14f) * d
                    paint.shader = mercuryShader
                    canvas.drawCircle(cx, cy + 32f * d, 15f * d, paint)
                    rect.set(cx - 6f * d, cy + 22f * d - fillH, cx + 6f * d, cy + 28f * d)
                    canvas.drawRoundRect(rect, 6f * d, 6f * d, paint)
                    paint.shader = null
                }
            }
        }
    }
}

package com.alkisstam.sidebar

import android.animation.*
import android.app.*
import android.content.*
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.accessibilityservice.AccessibilityService
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.app.usage.UsageStatsManager
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.os.*
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.*
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.core.graphics.ColorUtils
import android.content.res.ColorStateList
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import rikka.shizuku.Shizuku

class SidebarOverlayService : Service() {

    private lateinit var wm: WindowManager
    private var handleView: View? = null
    private var handleViewAlt: View? = null
    private var pillInnerView: View? = null
    private var pillInnerViewAlt: View? = null
    private var lastActiveSide = "right"
    private var panelView: View? = null
    private var dismissOverlay: View? = null
    private var allAppsView: View? = null
    private var allAppsDismissOverlay: View? = null
    private var contextMenuView: View? = null
    private var showingDrawer = false
    private var shown = false

    private var vibrationEnabled = true

    private var controlsPanelView: View? = null
    private var volumePanelView: View? = null

    private val iconTypeface: android.graphics.Typeface by lazy {
        android.graphics.Typeface.createFromAsset(assets, "fonts/MaterialIcons-Regular.ttf")
    }

    private val appLoadExecutor = Executors.newSingleThreadExecutor()
    // Keyed by package name; populated on service start so panel and drawer open instantly.
    private val appIconCache = ConcurrentHashMap<String, Pair<String, Drawable>>()
    @Volatile private var cachedAllApps: List<Triple<String, String, Drawable>>? = null
    @Volatile private var cachedRecentApps: List<String> = emptyList()

    // Fullscreen detection — only active when auto-hide-fullscreen pref is on.
    // 2 s interval is plenty; tighter polling prevents deep-sleep unnecessarily.
    private val fsHandler = Handler(Looper.getMainLooper())
    private val fsRunnable = object : Runnable {
        override fun run() {
            if (!shown) {
                val vis = if (isSystemFullscreen()) View.INVISIBLE else View.VISIBLE
                handleView?.visibility = vis
                handleViewAlt?.visibility = vis
            }
            fsHandler.postDelayed(this, 2000)
        }
    }

    // Torch state
    private var torchEnabled = false
    private var torchCameraId: String? = null
    private var cameraManager: CameraManager? = null
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCameraId) torchEnabled = enabled
        }
    }

    // ── Freeform Chrome ───────────────────────────────────────────────────────
    private val freeformTitles      = mutableMapOf<Int, View>()
    private val freeformTitleParams = mutableMapOf<Int, WindowManager.LayoutParams>()
    private val freeformResizes     = mutableMapOf<Int, View>()
    private val freeformResizeParams= mutableMapOf<Int, WindowManager.LayoutParams>()
    private val freeformBounds      = mutableMapOf<Int, Rect>()
    private val freeformComponents  = mutableMapOf<Int, String>()
    private val freeformRootTasks   = mutableMapOf<Int, Int>()
    // Tasks already re-pinned after going behind; touched only from poll threads.
    private val freeformBehindTasks = ConcurrentHashMap.newKeySet<Int>()
    // Restores flags left on if the process died while a freeform window was open.
    private val restoreOnShizukuBinder = Shizuku.OnBinderReceivedListener {
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            Handler(Looper.getMainLooper()).post { restoreIfNoFreeformWindows() }
        }
    }
    private val chromePollHandler   = Handler(Looper.getMainLooper())
    private val chromePollRunnable  = object : Runnable {
        override fun run() {
            pollFreeformTasks()
            if (freeformTitles.isNotEmpty()) chromePollHandler.postDelayed(this, 2000)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                // No point polling for fullscreen state while the screen is off.
                fsHandler.removeCallbacks(fsRunnable)
                return
            }
            if (!Settings.canDrawOverlays(context)) return
            Handler(Looper.getMainLooper()).post {
                if (handleView?.windowToken == null) {
                    addHandle()
                } else {
                    val autoHide = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
                        .getBoolean(Prefs.AUTO_HIDE_FULLSCREEN, false)
                    if (autoHide) {
                        fsHandler.removeCallbacks(fsRunnable)
                        fsHandler.post(fsRunnable)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        if (getSharedPreferences(Prefs.FILE, MODE_PRIVATE).contains(Prefs.FREEFORM_SAVED_SETTINGS)) {
            Shizuku.addBinderReceivedListenerSticky(restoreOnShizukuBinder)
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)

        cameraManager = getSystemService(CAMERA_SERVICE) as? CameraManager
        cameraManager?.let { cm ->
            try {
                torchCameraId = cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                torchCameraId?.let {
                    cm.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
                }
            } catch (e: Exception) { Log.w(TAG, "Torch init failed", e) }
        }

        if (Settings.canDrawOverlays(this)) {
            Handler(Looper.getMainLooper()).post { addHandle() }
        }
        appLoadExecutor.submit { prefetchAppData() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Settings.canDrawOverlays(this)) {
            Handler(Looper.getMainLooper()).post { refreshHandle() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        fsHandler.removeCallbacks(fsRunnable)
        appLoadExecutor.shutdown()
        runCatching { unregisterReceiver(screenReceiver) }
        torchCameraId?.let { runCatching { cameraManager?.unregisterTorchCallback(torchCallback) } }
        Handler(Looper.getMainLooper()).post {
            handleView?.let { runCatching { wm.removeView(it) } }
            handleViewAlt?.let { runCatching { wm.removeView(it) } }
            panelView?.let { runCatching { wm.removeView(it) } }
            dismissOverlay?.let { runCatching { wm.removeView(it) } }
            allAppsView?.let { runCatching { wm.removeView(it) } }
            allAppsDismissOverlay?.let { runCatching { wm.removeView(it) } }
            contextMenuView?.let { runCatching { wm.removeView(it) } }
            freeformTitles.keys.toList().forEach { removeFreeformChrome(it) }
        }
        chromePollHandler.removeCallbacks(chromePollRunnable)
        Shizuku.removeBinderReceivedListener(restoreOnShizukuBinder)
    }

    private fun refreshHandle() {
        fsHandler.removeCallbacks(fsRunnable)
        handleView?.let { runCatching { wm.removeView(it) } }
        handleViewAlt?.let { runCatching { wm.removeView(it) } }
        handleView = null; handleViewAlt = null
        pillInnerView = null; pillInnerViewAlt = null
        addHandle()
    }

    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    // ── Prefs ─────────────────────────────────────────────────────────────────

    data class PillPrefs(
        val height: Int, val width: Int, val position: Float,
        val side: String, val opacity: Float, val theme: String,
        val panelColor: String
    )

    data class OverlayPrefs(
        val autoHideFullscreen: Boolean,
        val showLabels: Boolean,
        val vibration: Boolean,
        val sensitivity: Int,
        val quickControlsEnabled: Boolean,
        val showTorch: Boolean,
        val showAutoRotate: Boolean,
        val showAutoBrightness: Boolean,
        val showRingerMode: Boolean,
        val showAllApps: Boolean,
        val showEdit: Boolean,
        val gesturesEnabled: Boolean,
        val gestureSwipeIn: String,
        val gestureSwipeUp: String,
        val gestureSwipeDown: String,
        val gestureDoubleTap: String,
        val showBrightnessSlider: Boolean,
        val showQuickShare: Boolean,
        val showRecentApps: Boolean,
        val showKeyboardOnAllApps: Boolean,
        val showPower: Boolean,
        val showQr: Boolean,
        val showDnd: Boolean,
        val showVolume: Boolean,
        val controlTilesOrder: List<String>,
        val freeformWindows: Boolean,
        val panelOutline: Boolean,
        val freeformOnTap: Boolean
    )

    private fun pillPrefs(): PillPrefs {
        val p = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
        val themeChoice = p.getString(Prefs.THEME_CHOICE, "system") ?: "system"
        val theme = if (themeChoice == "system") {
            val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (nightMode == Configuration.UI_MODE_NIGHT_YES) "dark" else "light"
        } else {
            p.getString(Prefs.PILL_THEME, "dark") ?: "dark"
        }
        return PillPrefs(
            p.getInt(Prefs.PILL_HEIGHT, 80), p.getInt(Prefs.PILL_WIDTH, 10),
            p.getFloat(Prefs.PILL_POSITION, 0.5f),
            p.getString(Prefs.PILL_SIDE, "right") ?: "right",
            p.getFloat(Prefs.PILL_OPACITY, 1.0f),
            theme,
            p.getString(Prefs.PANEL_COLOR, "") ?: ""
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        m3Cache.clear()
        Handler(Looper.getMainLooper()).post {
            if (shown) hidePanel()
            refreshHandle()
        }
    }

    // ── Material 3 theming ─────────────────────────────────────────────────────

    // Themed contexts (Material 3 + dynamic color) per light/dark; cleared on config change
    // so wallpaper / night-mode changes are picked up on the next rebuild.
    private val m3Cache = HashMap<Boolean, Pair<Context, M3Roles>>()

    private fun m3(light: Boolean): Pair<Context, M3Roles> = m3Cache.getOrPut(light) {
        val ctx = OverlayTheme.themedContext(this, light)
        ctx to OverlayTheme.roles(ctx)
    }

    /** Resolved colors for one overlay window. */
    private data class Palette(
        val ctx: Context,
        val roles: M3Roles,
        val light: Boolean,
        val panelBg: Int,
        val tileBg: Int,
        val onTile: Int,
        val tileActive: Int,
        val onTileActive: Int,
        val label: Int,
        val labelVariant: Int,
        val divider: Int,
        val outline: Int,
        val showOutline: Boolean,
    )

    /**
     * Panel surfaces use the M3 surface-container roles; a user-picked panel color replaces
     * only the surface, and the light/dark scheme used for content is chosen by its luminance
     * so text and tiles keep contrast. Accents (primary) always follow the dynamic scheme.
     */
    private fun palette(prefs: PillPrefs, alpha: Int = 248): Palette {
        val custom = prefs.panelColor.takeIf { it.isNotEmpty() }
            ?.let { runCatching { Color.parseColor(it) }.getOrNull() }
        val light = if (custom != null) ColorUtils.calculateLuminance(custom) > 0.45 else prefs.theme == "light"
        val (ctx, r) = m3(light)
        return Palette(
            ctx = ctx,
            roles = r,
            light = light,
            panelBg = ColorUtils.setAlphaComponent(custom ?: r.surfaceContainer, alpha),
            tileBg = if (custom != null) ColorUtils.setAlphaComponent(r.onSurface, 0x1F) else r.surfaceContainerHighest,
            onTile = r.onSurface,
            tileActive = r.primary,
            onTileActive = r.onPrimary,
            label = r.onSurface,
            labelVariant = r.onSurfaceVariant,
            divider = r.outlineVariant,
            outline = r.outline,
            showOutline = overlayPrefs().panelOutline,
        )
    }

    /** M3 card used as the root of every floating panel window. */
    private fun panelCard(pal: Palette, cornerRadiusDp: Int, elevationDp: Int = 6): MaterialCardView =
        MaterialCardView(pal.ctx).apply {
            setCardBackgroundColor(pal.panelBg)
            radius = dp(cornerRadiusDp).toFloat()
            cardElevation = dp(elevationDp).toFloat()
            strokeWidth = if (pal.showOutline) dp(1) else 0
            strokeColor = pal.outline
            preventCornerOverlap = true
        }

    private fun rippleBackground(ctx: Context, borderless: Boolean = false): Drawable? {
        val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless
                   else android.R.attr.selectableItemBackground
        val ta = ctx.obtainStyledAttributes(intArrayOf(attr))
        return try { ta.getDrawable(0) } finally { ta.recycle() }
    }

    /**
     * Applies an M3 type-scale style (size, weight/family, tracking). Attributes are resolved
     * against [ctx]'s Material theme, since the views themselves are built from the service.
     */
    private fun TextView.m3Text(ctx: Context, styleRes: Int, color: Int) {
        val attrs = intArrayOf(android.R.attr.textSize, android.R.attr.fontFamily, android.R.attr.letterSpacing)
        val ta = ctx.obtainStyledAttributes(styleRes, attrs)
        try {
            val size = ta.getDimensionPixelSize(0, -1)
            if (size > 0) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size.toFloat())
            ta.getString(1)?.let { typeface = Typeface.create(it, Typeface.NORMAL) }
            if (ta.hasValue(2)) letterSpacing = ta.getFloat(2, 0f)
        } finally { ta.recycle() }
        setTextColor(color)
    }

    private fun divider(pal: Palette, block: LinearLayout.LayoutParams.() -> Unit = {}) = View(this).apply {
        setBackgroundColor(pal.divider)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply(block)
    }

    private fun overlayPrefs(): OverlayPrefs {
        val p = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
        return OverlayPrefs(
            p.getBoolean(Prefs.AUTO_HIDE_FULLSCREEN, false),
            p.getBoolean(Prefs.SHOW_LABELS, true),
            p.getBoolean(Prefs.VIBRATION, true),
            p.getInt(Prefs.SWIPE_SENSITIVITY, 16),
            p.getBoolean(Prefs.QUICK_CONTROLS_ENABLED, true),
            p.getBoolean(Prefs.SHOW_TORCH, true),
            p.getBoolean(Prefs.SHOW_AUTO_ROTATE, true),
            p.getBoolean(Prefs.SHOW_AUTO_BRIGHTNESS, true),
            p.getBoolean(Prefs.SHOW_RINGER_MODE, true),
            p.getBoolean(Prefs.SHOW_ALL_APPS, true),
            p.getBoolean(Prefs.SHOW_EDIT, true),
            p.getBoolean(Prefs.GESTURES_ENABLED, true),
            p.getString(Prefs.GESTURE_SWIPE_IN, "panel") ?: "panel",
            p.getString(Prefs.GESTURE_SWIPE_UP, "none") ?: "none",
            p.getString(Prefs.GESTURE_SWIPE_DOWN, "notifications") ?: "notifications",
            p.getString(Prefs.GESTURE_DOUBLE_TAP, "none") ?: "none",
            p.getBoolean(Prefs.SHOW_BRIGHTNESS_SLIDER, false),
            p.getBoolean(Prefs.SHOW_QUICK_SHARE, false),
            p.getBoolean(Prefs.SHOW_RECENT_APPS, false),
            p.getBoolean(Prefs.SHOW_KEYBOARD_ON_ALL_APPS, false),
            p.getBoolean(Prefs.SHOW_POWER, false),
            p.getBoolean(Prefs.SHOW_QR, false),
            p.getBoolean(Prefs.SHOW_DND, false),
            p.getBoolean(Prefs.SHOW_VOLUME, true),
            run {
                val default = listOf("torch","rotate","brightness","ringer","share","power","qr","dnd")
                val json = p.getString(Prefs.CONTROL_TILES_ORDER, null) ?: return@run default
                try {
                    val arr = org.json.JSONArray(json)
                    (0 until arr.length()).map { arr.getString(it) }
                } catch (_: Exception) { default }
            },
            p.getBoolean(Prefs.FREEFORM_WINDOWS, false),
            p.getBoolean(Prefs.PANEL_OUTLINE, true),
            p.getBoolean(Prefs.FREEFORM_ON_TAP, true)
        )
    }

    // ── Handle ────────────────────────────────────────────────────────────────

    private fun handleParams(prefs: PillPrefs, side: String): WindowManager.LayoutParams {
        val pillHeight = dp(prefs.height)
        val screenHeight = resources.displayMetrics.heightPixels
        val yPos = (prefs.position * screenHeight - pillHeight / 2).toInt()
            .coerceIn(0, screenHeight - pillHeight)
        return WindowManager.LayoutParams(
            maxOf(dp(prefs.width), dp(24)), pillHeight,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = if (side == "left") Gravity.START or Gravity.TOP
                      else Gravity.END or Gravity.TOP
            x = dp(2)
            y = yPos
        }
    }

    private fun buildHandle(prefs: PillPrefs, oPrefs: OverlayPrefs, side: String): Pair<View, View> {
        val pill = View(this).apply {
            background = PullTabDrawable(highlighted = false, prefs.theme, prefs.panelColor)
            alpha = prefs.opacity
        }
        val container = FrameLayout(this).apply {
            addView(pill, FrameLayout.LayoutParams(dp(prefs.width), FrameLayout.LayoutParams.MATCH_PARENT).apply {
                gravity = if (side == "left") Gravity.START else Gravity.END
            })
        }
        installSwipeListener(container, oPrefs.sensitivity, side)
        wm.addView(container, handleParams(prefs, side))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            container.post {
                container.systemGestureExclusionRects = listOf(
                    android.graphics.Rect(0, 0, container.width, container.height)
                )
            }
        }
        return Pair(container, pill)
    }

    private fun addHandle() {
        val prefs = pillPrefs()
        val oPrefs = overlayPrefs()
        vibrationEnabled = oPrefs.vibration
        val primarySide = if (prefs.side == "both") "left" else prefs.side
        val (c, p) = buildHandle(prefs, oPrefs, primarySide)
        handleView = c; pillInnerView = p
        if (prefs.side == "both") {
            val (cR, pR) = buildHandle(prefs, oPrefs, "right")
            handleViewAlt = cR; pillInnerViewAlt = pR
            lastActiveSide = "right"
        }
        if (oPrefs.autoHideFullscreen) {
            fsHandler.removeCallbacks(fsRunnable)
            fsHandler.post(fsRunnable)
        }
    }

    private fun installSwipeListener(handle: View, sensitivityDp: Int = 16, triggerSide: String = "right") {
        var downX = 0f
        var downY = 0f
        var lastTapTime = 0L
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; true }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    val adx = Math.abs(dx)
                    val ady = Math.abs(dy)
                    val threshold = dp(sensitivityDp)
                    val oPrefs = overlayPrefs()
                    when {
                        adx >= threshold && adx > ady -> {
                            lastActiveSide = triggerSide
                            if (oPrefs.gesturesEnabled) executeGestureAction(oPrefs.gestureSwipeIn)
                            else toggle()
                        }
                        oPrefs.gesturesEnabled && ady >= threshold && ady > adx && dy < 0 -> executeGestureAction(oPrefs.gestureSwipeUp)
                        oPrefs.gesturesEnabled && ady >= threshold && ady > adx && dy > 0 -> executeGestureAction(oPrefs.gestureSwipeDown)
                        adx < dp(8) && ady < dp(8) -> {
                            val now = System.currentTimeMillis()
                            if (now - lastTapTime < 300L) {
                                if (oPrefs.gesturesEnabled) executeGestureAction(oPrefs.gestureDoubleTap)
                                lastTapTime = 0L
                            } else {
                                lastTapTime = now
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> true
                else -> false
            }
        }
    }

    private fun executeGestureAction(action: String) {
        when (action) {
            "panel"          -> toggle()
            "notifications"  -> expandStatusBar(quick = false)
            "quick_settings" -> expandStatusBar(quick = true)
            "all_apps"       -> { if (!shown && !showingDrawer) showAllAppsDrawer() }
        }
    }

    private fun expandStatusBar(quick: Boolean) {
        try {
            val sbm = getSystemService("statusbar")
            val method = if (quick) "expandSettingsPanel" else "expandNotificationsPanel"
            sbm?.javaClass?.getMethod(method)?.invoke(sbm)
        } catch (e: Exception) { Log.w(TAG, "expandStatusBar($quick) failed", e) }
    }

    private fun vibrate() {
        if (!vibrationEnabled) return
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION") vib.vibrate(30)
        }
    }

    private fun toggle() {
        vibrate()
        if (shown) hidePanel() else showPanel()
    }

    // ── Panel ─────────────────────────────────────────────────────────────────

    private fun showPanel() {
        if (shown) return
        shown = true
        val prefs = pillPrefs()
        val oPrefs = overlayPrefs()
        val pkgs = loadFavorites()
        val pm = packageManager
        val light = prefs.theme == "light"
        val effectiveSide = if (prefs.side == "both") lastActiveSide else prefs.side

        val screenHeight = resources.displayMetrics.heightPixels
        // Tools(56)+divider(1)+padding(12)+6 cells×68dp
        val maxPanelHeight = dp(477)
        val recents = if (oPrefs.showRecentApps) cachedRecentApps.take(4) else emptyList()
        val totalAppCount = recents.size + pkgs.size
        val appH = if (totalAppCount == 0) dp(60) else totalAppCount * dp(68)
        val panelHeight = (dp(57) + appH).coerceAtMost(maxPanelHeight).coerceAtMost(screenHeight)
        val handleCenterY = (prefs.position * screenHeight).toInt()
        val panelY = (handleCenterY - panelHeight / 2).coerceIn(0, maxOf(0, screenHeight - panelHeight))

        val overlay = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { hidePanel() }
        }
        wm.addView(overlay, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ))
        dismissOverlay = overlay

        val pal = palette(prefs, 248)
        val labelColor = pal.label
        val emptyColor = pal.labelVariant
        val iconColor  = pal.labelVariant

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val root = panelCard(pal, 28).apply {
            addView(content, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        val toolsBtn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56))
            isClickable = true
            isFocusable = true
            background = rippleBackground(pal.ctx)
        }
        toolsBtn.addView(TextView(this).apply {
            text = ""
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(iconColor)
            typeface = iconTypeface
        })
        toolsBtn.addView(TextView(this).apply {
            text = "Tools"
            m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelSmall, iconColor)
            textSize = 9f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        })
        toolsBtn.setOnClickListener { toggleControlsPanel(prefs, oPrefs, effectiveSide, panelY) }
        content.addView(toolsBtn)

        content.addView(divider(pal) { marginStart = dp(12); marginEnd = dp(12) })

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }

        fun loadCell(pkg: String): View? {
            val cached = appIconCache[pkg]
            val cell = if (cached != null) {
                makeAppCell(pkg, cached.first, cached.second, labelColor, false, pal = pal)
            } else {
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    makeAppCell(pkg, pm.getApplicationLabel(info).toString(),
                        pm.getApplicationIcon(pkg), labelColor, false, pal = pal)
                } catch (e: Exception) { null }
            }
            return cell?.also { v ->
                (v as? ViewGroup)?.getChildAt(0)?.let { iv ->
                    iv.clipToOutline = true
                    iv.outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: android.graphics.Outline) {
                            outline.setOval(0, 0, view.width, view.height)
                        }
                    }
                }
            }
        }

        for (pkg in recents) {
            loadCell(pkg)?.let { cell ->
                cell.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                container.addView(cell)
            }
        }
        if (recents.isNotEmpty() && pkgs.isNotEmpty()) {
            container.addView(divider(pal) {
                marginStart = dp(12); marginEnd = dp(12); topMargin = dp(4); bottomMargin = dp(4)
            })
        }

        if (pkgs.isEmpty() && recents.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "No\nfavs"
                m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelMedium, emptyColor)
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(16), dp(4), dp(16))
            })
        } else {
            for (pkg in pkgs) {
                loadCell(pkg)?.let { cell ->
                    cell.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    container.addView(cell)
                }
            }
        }

        scroll.addView(container)
        content.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val panelGravity = if (effectiveSide == "left") Gravity.START or Gravity.TOP
                           else Gravity.END or Gravity.TOP
        wm.addView(root, WindowManager.LayoutParams(
            dp(64), panelHeight,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = panelGravity; x = dp(8); y = panelY })

        panelView = root
        handleView?.visibility = View.INVISIBLE
        handleViewAlt?.visibility = View.INVISIBLE

        val slideFrom = if (effectiveSide == "left") -dp(64).toFloat() else dp(64).toFloat()
        root.translationX = slideFrom
        root.alpha = 0f
        root.scaleX = 0.92f
        root.scaleY = 0.96f
        root.animate().withLayer()
            .translationX(0f).alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(220).setInterpolator(DecelerateInterpolator(2.5f))
            .start()
    }

    private fun toggleControlsPanel(prefs: PillPrefs, oPrefs: OverlayPrefs, effectiveSide: String, panelY: Int) {
        volumePanelView?.let { runCatching { wm.removeViewImmediate(it) } }
        volumePanelView = null

        val existing = controlsPanelView
        if (existing != null) {
            controlsPanelView = null
            val slideTo = if (effectiveSide == "left") -dp(220).toFloat() else dp(220).toFloat()
            existing.animate().withLayer()
                .translationX(slideTo).alpha(0f)
                .setDuration(160).setInterpolator(AccelerateInterpolator(2.2f))
                .withEndAction { runCatching { wm.removeViewImmediate(existing) } }
                .start()
            return
        }

        val pal = palette(prefs, 248)

        val ctrlContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val ctrl = panelCard(pal, 24).apply { addView(ctrlContent) }

        if (oPrefs.showBrightnessSlider) {
            val sliderRow = makeBrightnessSliderRow(
                "", getBrightness(), 0, 255, pal
            ) { setBrightness(it) }
            ctrlContent.addView(sliderRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { bottomMargin = dp(6) })
        }

        val tileBuilders: Map<String, (() -> View)?> = mapOf(
            "torch"      to (if (oPrefs.showTorch)        ({ makeControlTile("Torch",   { "" }, pal, { torchEnabled },          { if (torchEnabled) "On" else "Off" })           { toggleTorch() } }) else null),
            "rotate"     to (if (oPrefs.showAutoRotate)   ({ makeControlTile("Rotate",  { "" }, pal, { isAutoRotateEnabled() },  { if (isAutoRotateEnabled()) "On" else "Off" })  { toggleAutoRotate() } }) else null),
            "brightness" to (if (oPrefs.showAutoBrightness)({ makeControlTile("Brightness", { "" }, pal, { isAutoBrightnessEnabled() }, { if (isAutoBrightnessEnabled()) "Auto" else "Manual" }) { toggleAutoBrightness() } }) else null),
            "ringer"     to (if (oPrefs.showRingerMode)   ({ makeControlTile("Ringer",  { getRingerIcon() }, pal, { isRingerActive() }, { getRingerSubtitle() })                        { toggleRingerMode() } }) else null),
            "share"      to (if (oPrefs.showQuickShare)   ({ makeControlTile("Share",   { "" }, pal, { false },                 { "" })                                          { launchQuickShare() } }) else null),
            "power"      to (if (oPrefs.showPower)        ({ makeControlTile("Power",   { "" }, pal, { false },                 { "" })                                          { openPowerMenu() } }) else null),
            "qr"         to (if (oPrefs.showQr)           ({ makeControlTile("QR Scan", { "" }, pal, { false },                 { "" })                                          { launchQrScanner() } }) else null),
            "dnd"        to (if (oPrefs.showDnd)          ({ makeControlTile("DND",     { if (isDndEnabled()) "" else "" }, pal, { isDndEnabled() }, { if (isDndEnabled()) "On" else "Off" }) { toggleDnd() } }) else null),
        )
        val knownOrder = oPrefs.controlTilesOrder
        val tileViews = mutableListOf<View>()
        for (id in knownOrder) tileBuilders[id]?.invoke()?.let { tileViews.add(it) }
        for ((id, builder) in tileBuilders) {
            if (id !in knownOrder) builder?.invoke()?.let { tileViews.add(it) }
        }

        tileViews.chunked(3).forEachIndexed { idx, chunk ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0 || oPrefs.showBrightnessSlider) topMargin = dp(6) }
            }
            chunk.forEach { row.addView(it) }
            repeat(3 - chunk.size) {
                row.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                        marginStart = dp(3); marginEnd = dp(3)
                    }
                })
            }
            ctrlContent.addView(row)
        }

        val actRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (tileViews.isNotEmpty() || oPrefs.showBrightnessSlider) topMargin = dp(6) }
        }
        if (oPrefs.showVolume) actRow.addView(makeControlTile("Volume", { "" }, pal,
            { false }, { "" }) { toggleVolumePanel(prefs, effectiveSide, panelY) })
        actRow.addView(makeControlTile("All Apps", { "" }, pal,
            { false }, { "" }) { showAllAppsDrawer() })
        actRow.addView(makeControlTile("Edit", { "" }, pal,
            { false }, { "" }) {
            hidePanel()
            getSharedPreferences(Prefs.FILE, MODE_PRIVATE).edit().putString(Prefs.LAUNCH_TAB, "apps").apply()
            packageManager.getLaunchIntentForPackage(packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT) }
                ?.let { startActivity(it) }
        })
        ctrlContent.addView(actRow)

        val screenHeight = resources.displayMetrics.heightPixels
        val panelGravity = if (effectiveSide == "left") Gravity.START or Gravity.TOP
                           else Gravity.END or Gravity.TOP
        wm.addView(ctrl, WindowManager.LayoutParams(
            dp(220), WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = panelGravity; x = dp(76); y = panelY.coerceIn(0, maxOf(0, screenHeight - dp(200))) })

        controlsPanelView = ctrl

        val slideFrom = if (effectiveSide == "left") -dp(220).toFloat() else dp(220).toFloat()
        ctrl.translationX = slideFrom
        ctrl.alpha = 0f
        ctrl.animate().withLayer()
            .translationX(0f).alpha(1f)
            .setDuration(220).setInterpolator(DecelerateInterpolator(2.5f))
            .start()
    }

    private fun toggleVolumePanel(prefs: PillPrefs, effectiveSide: String, panelY: Int) {
        controlsPanelView?.let { runCatching { wm.removeViewImmediate(it) } }
        controlsPanelView = null

        val existing = volumePanelView
        if (existing != null) {
            volumePanelView = null
            val slideTo = if (effectiveSide == "left") -dp(220).toFloat() else dp(220).toFloat()
            existing.animate().withLayer()
                .translationX(slideTo).alpha(0f)
                .setDuration(160).setInterpolator(AccelerateInterpolator(2.2f))
                .withEndAction { runCatching { wm.removeViewImmediate(existing) } }
                .start()
            return
        }

        val pal = palette(prefs, 248)
        val labelColor = pal.labelVariant

        val am = getSystemService(AUDIO_SERVICE) as AudioManager

        val volContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(12), dp(8), dp(12))
        }
        val ctrl = panelCard(pal, 24).apply { addView(volContent) }

        val streams = listOf(
            Triple(AudioManager.STREAM_MUSIC,        "", "Media"),
            Triple(AudioManager.STREAM_RING,         "", "Ring"),
            Triple(AudioManager.STREAM_NOTIFICATION, "", "Notif"),
            Triple(AudioManager.STREAM_ALARM,        "", "Alarm")
        )

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        for ((stream, icon, label) in streams) {
            val maxVol = am.getStreamMaxVolume(stream)
            val curVol = am.getStreamVolume(stream)

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                clipChildren = false
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            // M3 tonal icon button
            col.addView(TextView(this).apply {
                text = icon
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(pal.roles.onSecondaryContainer)
                typeface = iconTypeface
                background = GradientDrawable().apply {
                    setColor(pal.roles.secondaryContainer); cornerRadius = dp(20).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            })

            val sliderVisualW = dp(40)
            val sliderVisualH = dp(160)
            val frame = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(sliderVisualW, sliderVisualH).apply { topMargin = dp(10) }
            }
            // Material 3 slider (thick track), rotated to run bottom → top.
            val slider = makeM3Slider(pal, 0f, maxOf(1, maxVol).toFloat(), curVol.toFloat()) { v ->
                am.setStreamVolume(stream, v.toInt(), 0)
            }.apply {
                rotation = -90f
                layoutParams = FrameLayout.LayoutParams(sliderVisualH, sliderVisualW, Gravity.CENTER)
            }
            frame.addView(slider)
            col.addView(frame)

            col.addView(TextView(this).apply {
                text = label
                m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelSmall, labelColor)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            })

            row.addView(col)
        }
        volContent.addView(row)

        val screenHeight = resources.displayMetrics.heightPixels
        val panelGravity = if (effectiveSide == "left") Gravity.START or Gravity.TOP
                           else Gravity.END or Gravity.TOP
        wm.addView(ctrl, WindowManager.LayoutParams(
            dp(220), WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = panelGravity; x = dp(76); y = panelY.coerceIn(0, maxOf(0, screenHeight - dp(300))) })

        volumePanelView = ctrl

        val slideFrom = if (effectiveSide == "left") -dp(220).toFloat() else dp(220).toFloat()
        ctrl.translationX = slideFrom
        ctrl.alpha = 0f
        ctrl.animate().withLayer()
            .translationX(0f).alpha(1f)
            .setDuration(220).setInterpolator(DecelerateInterpolator(2.5f))
            .start()
    }

    private fun hidePanel() {
        if (!shown) return
        shown = false
        appLoadExecutor.submit { cachedRecentApps = getRecentApps(4) }
        controlsPanelView?.let { runCatching { wm.removeViewImmediate(it) } }
        controlsPanelView = null
        volumePanelView?.let { runCatching { wm.removeViewImmediate(it) } }
        volumePanelView = null
        val panel = panelView ?: run {
            dismissOverlay?.let { runCatching { wm.removeViewImmediate(it) } }
            dismissOverlay = null
            handleView?.visibility = View.VISIBLE
            handleViewAlt?.visibility = View.VISIBLE
            return
        }
        panelView = null
        val prefs = pillPrefs()
        val effectiveSide = if (prefs.side == "both") lastActiveSide else prefs.side
        val overlay = dismissOverlay
        dismissOverlay = null
        val handle = handleView
        val handleAlt = handleViewAlt

        val slideTo = if (effectiveSide == "left") -dp(64).toFloat() else dp(64).toFloat()
        panel.animate().withLayer()
            .translationX(slideTo).alpha(0f)
            .setDuration(160).setInterpolator(AccelerateInterpolator(2.2f))
            .withEndAction {
                panel.alpha = 0f
                runCatching { wm.removeViewImmediate(panel) }
                overlay?.let { runCatching { wm.removeViewImmediate(it) } }
                if (!showingDrawer) {
                    handle?.visibility = View.VISIBLE
                    handleAlt?.visibility = View.VISIBLE
                }
            }
            .start()
    }

    // ── All Apps drawer ───────────────────────────────────────────────────────

    private fun showAllAppsDrawer() {
        showingDrawer = true
        hidePanel()
        vibrate()
        val p = pillPrefs()
        val oPrefs = overlayPrefs()
        val light = p.theme == "light"
        val dm = resources.displayMetrics
        val drawerW = (dm.widthPixels * 0.8).toInt()
        val drawerH = (dm.heightPixels * 0.72).toInt()

        val pal = palette(p, 252)
        val labelColor = pal.label

        val dismissView = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { hideAllAppsDrawer() }
        }
        wm.addView(dismissView, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ))
        allAppsDismissOverlay = dismissView

        val drawerContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val root = panelCard(pal, 28, elevationDp = 8).apply {
            addView(drawerContent, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        // Header row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(16), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        header.addView(TextView(this).apply {
            text = "All Apps"
            m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_TitleLarge, pal.label)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        // M3 standard icon button (close)
        header.addView(MaterialButton(pal.ctx, null,
            com.google.android.material.R.attr.materialIconButtonStyle).apply {
            text = ""
            typeface = iconTypeface
            textSize = 22f
            setTextColor(pal.labelVariant)
            contentDescription = "Close"
            setOnClickListener { hideAllAppsDrawer() }
        })
        drawerContent.addView(header)

        // M3 search bar (filled text field, full-rounded, leading search icon)
        val searchLayout = TextInputLayout(pal.ctx, null,
            com.google.android.material.R.attr.textInputFilledStyle).apply {
            isHintEnabled = false
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
            boxBackgroundColor = pal.roles.surfaceContainerHigh
            val r = dp(28).toFloat()
            setBoxCornerRadii(r, r, r, r)
            boxStrokeWidth = 0
            boxStrokeWidthFocused = 0
            startIconDrawable = androidx.core.content.ContextCompat.getDrawable(
                pal.ctx, com.google.android.material.R.drawable.ic_search_black_24)
            setStartIconTintList(ColorStateList.valueOf(pal.labelVariant))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(8), dp(16), dp(8)) }
        }
        val searchBox = TextInputEditText(searchLayout.context).apply {
            hint = "Search apps"
            setTextColor(pal.label)
            setHintTextColor(pal.labelVariant)
            setPadding(paddingLeft, dp(14), paddingRight, dp(14))
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
        }
        searchLayout.addView(searchBox)
        drawerContent.addView(searchLayout)

        // Scrollable grid
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(16))
        }
        grid.addView(TextView(this).apply {
            text = "Loading…"
            setTextColor(pal.labelVariant)
            gravity = Gravity.CENTER
            setPadding(0, dp(40), 0, dp(40))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        scroll.addView(grid)
        drawerContent.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        wm.addView(root, WindowManager.LayoutParams(
            drawerW, drawerH,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (oPrefs.showKeyboardOnAllApps) {
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            }
        })
        allAppsView = root

        root.alpha = 0f; root.scaleX = 0.92f; root.scaleY = 0.92f
        root.animate().withLayer().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(240).setInterpolator(OvershootInterpolator(1.0f)).start()

        if (oPrefs.showKeyboardOnAllApps) {
            searchBox.post {
                searchBox.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(searchBox, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }

        val pm = packageManager
        val appList = mutableListOf<Triple<String, String, Drawable>>()
        var currentFiltered = listOf<Triple<String, String, Drawable>>()

        fun rebuildGrid(query: String) {
            val filtered = if (query.isEmpty()) appList
                           else appList.filter { it.second.lowercase().contains(query.lowercase()) }
            currentFiltered = filtered
            grid.removeAllViews()
            if (filtered.isEmpty()) {
                grid.addView(TextView(this).apply {
                    text = if (query.isEmpty()) "" else "No results"
                    setTextColor(pal.labelVariant)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(40), 0, dp(40))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                })
                return
            }
            var row: LinearLayout? = null
            for ((i, app) in filtered.withIndex()) {
                if (i % 4 == 0) {
                    row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    }
                    grid.addView(row)
                }
                val (pkg, name, icon) = app
                row?.addView(makeAppCell(pkg, name, icon, labelColor, true,
                    isHighlighted = query.isNotEmpty() && i == 0, pal = pal) {
                    hideAllAppsDrawer()
                    doLaunch(pkg)
                })
            }
            val rem = filtered.size % 4
            if (rem != 0) repeat(4 - rem) {
                row?.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
            }
        }

        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { rebuildGrid(s?.toString() ?: "") }
        })

        searchBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                currentFiltered.firstOrNull()?.let { (pkg, _, _) ->
                    hideAllAppsDrawer()
                    doLaunch(pkg)
                }
                true
            } else false
        }

        val snapshot = cachedAllApps
        if (snapshot != null) {
            appList.addAll(snapshot)
            rebuildGrid(searchBox.text.toString())
        } else {
            appLoadExecutor.submit {
                try {
                    val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
                    @Suppress("DEPRECATION")
                    val rawApps: List<ResolveInfo> = pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
                    val entries = rawApps.sortedBy { it.loadLabel(pm).toString().lowercase() }.mapNotNull { app ->
                        val pkg = app.activityInfo.packageName
                        val name = app.loadLabel(pm).toString()
                        try { Triple(pkg, name, pm.getApplicationIcon(pkg)) }
                        catch (e: Exception) { Log.w(TAG, "No icon for $pkg", e); null }
                    }
                    Handler(Looper.getMainLooper()).post {
                        if (allAppsView == null) return@post
                        appList.addAll(entries)
                        rebuildGrid(searchBox.text.toString())
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load app list", e)
                }
            }
        }
    }

    private fun hideAllAppsDrawer() {
        val drawer = allAppsView ?: return
        allAppsView = null
        showingDrawer = false
        val dismiss = allAppsDismissOverlay
        allAppsDismissOverlay = null
        val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(drawer.windowToken, 0)
        handleView?.visibility = View.VISIBLE
        handleViewAlt?.visibility = View.VISIBLE
        drawer.animate().withLayer().alpha(0f).scaleX(0.92f).scaleY(0.92f)
            .setDuration(160).setInterpolator(AccelerateInterpolator(1.5f))
            .withEndAction {
                runCatching { wm.removeViewImmediate(drawer) }
                dismiss?.let { runCatching { wm.removeViewImmediate(it) } }
            }
            .start()
    }

    // ── Control tile helpers ──────────────────────────────────────────────────

    private fun makeControlTile(
        label: String,
        getIcon: () -> String,
        pal: Palette,
        getActive: () -> Boolean,
        getSubtitle: () -> String,
        swipeGd: GestureDetector? = null,
        onClick: () -> Unit
    ): View {
        // M3 tile: filled card, primary when active, surface-container-highest otherwise.
        val tile = MaterialCardView(pal.ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                marginStart = dp(3); marginEnd = dp(3)
            }
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            isClickable = true
            isFocusable = true
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        tile.addView(inner, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val iconTv = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER
            typeface = iconTypeface
        }
        val labelTv = TextView(this).apply {
            text = label
            m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelSmall, pal.onTile)
            textSize = 10f
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        val subtitleTv = TextView(this).apply {
            m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelSmall, pal.onTile)
            textSize = 9f
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(1) }
        }

        fun update() {
            val active = getActive()
            val fg = if (active) pal.onTileActive else pal.onTile
            tile.setCardBackgroundColor(if (active) pal.tileActive else pal.tileBg)
            tile.rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 0x1F))
            iconTv.setTextColor(fg)
            labelTv.setTextColor(fg)
            subtitleTv.setTextColor(ColorUtils.setAlphaComponent(fg, 0xCC))
            iconTv.text = getIcon()
            subtitleTv.text = getSubtitle()
            subtitleTv.visibility = if (subtitleTv.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        update()

        tile.setOnClickListener {
            onClick()
            Handler(Looper.getMainLooper()).postDelayed({ update() }, 120)
        }
        var touchDownX = 0f; var touchDownY = 0f; var touchSwiped = false
        tile.setOnTouchListener { _, event ->
            swipeGd?.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.rawX; touchDownY = event.rawY; touchSwiped = false
                    tile.animate().withLayer().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                }
                MotionEvent.ACTION_MOVE ->
                    if (Math.abs(event.rawX - touchDownX) > dp(8) ||
                        Math.abs(event.rawY - touchDownY) > dp(8)) touchSwiped = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    tile.animate().withLayer().scaleX(1f).scaleY(1f).setDuration(160)
                        .setInterpolator(OvershootInterpolator(1.8f)).start()
            }
            touchSwiped
        }

        inner.addView(iconTv)
        inner.addView(labelTv)
        inner.addView(subtitleTv)
        return tile
    }

    // ── Control tile state & toggles ──────────────────────────────────────────

    private fun isAutoRotateEnabled(): Boolean = try {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 1
    } catch (_: Settings.SettingNotFoundException) { false }

    private fun isAutoBrightnessEnabled(): Boolean = try {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) ==
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    } catch (_: Settings.SettingNotFoundException) { false }

    private fun toggleTorch() {
        val cid = torchCameraId ?: return
        try { cameraManager?.setTorchMode(cid, !torchEnabled) }
        catch (e: Exception) { Log.w(TAG, "Torch toggle failed", e) }
    }

    private fun toggleAutoRotate() {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName"))
                .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            return
        }
        Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION,
            if (isAutoRotateEnabled()) 0 else 1)
    }

    private fun toggleAutoBrightness() {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName"))
                .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            return
        }
        val new = if (isAutoBrightnessEnabled()) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                  else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, new)
    }

    // ── Ringer helpers ────────────────────────────────────────────────────────

    private fun getRingerMode(): Int =
        (getSystemService(AUDIO_SERVICE) as AudioManager).ringerMode

    private fun getRingerIcon(): String = when (getRingerMode()) {
        AudioManager.RINGER_MODE_SILENT  -> "\uE7F6"  // notifications_off
        AudioManager.RINGER_MODE_VIBRATE -> "\uE62D"  // vibration
        else                             -> "\uE7F4"  // notifications
    }

    private fun getRingerSubtitle(): String = when (getRingerMode()) {
        AudioManager.RINGER_MODE_SILENT  -> "Silent"
        AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
        else                             -> "Normal"
    }

    private fun isRingerActive(): Boolean =
        getRingerMode() != AudioManager.RINGER_MODE_NORMAL

    private fun toggleRingerMode() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val next = when (am.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL  -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE ->
                if (nm.isNotificationPolicyAccessGranted) AudioManager.RINGER_MODE_SILENT
                else AudioManager.RINGER_MODE_NORMAL
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        try { am.ringerMode = next } catch (e: Exception) { Log.w(TAG, "Ringer toggle failed", e) }
    }

    private fun launchQuickShare() {
        hidePanel()
        val candidates = listOf(
            Intent("com.google.android.gms.RECEIVE_NEARBY").setType("*/*"),
            Intent("com.google.android.gms.nearby.sharing.UNIFIED").setType("*/*"),
            Intent().setComponent(android.content.ComponentName(
                "com.google.android.gms",
                "com.google.android.gms.nearby.sharing.main.MainActivity"
            )),
            Intent("android.settings.NEARBY_SHARING_SETTINGS")
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent); return }
            catch (e: Exception) { Log.w(TAG, "QuickShare intent failed: $intent — ${e.message}") }
        }
    }

    private fun openPowerMenu() {
        hidePanel()
        val svc = SidebarAccessibilityService.instance
        if (svc != null) svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        else startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }

    private fun launchQrScanner() {
        hidePanel()
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("zxing://scan/")),
            Intent().setComponent(ComponentName("com.google.ar.lens",
                "com.google.vr.apps.ornament.app.lens.LensLauncherActivity")),
            Intent().setComponent(ComponentName("com.oppo.camera",
                "com.oppo.camera.activity.OppoCameraActivity")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent); return }
            catch (e: Exception) { Log.w(TAG, "QR intent failed: ${e.message}") }
        }
    }

    private fun isDndEnabled(): Boolean {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    private fun toggleDnd() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            return
        }
        val next = if (isDndEnabled()) NotificationManager.INTERRUPTION_FILTER_ALL
                   else NotificationManager.INTERRUPTION_FILTER_NONE
        try { nm.setInterruptionFilter(next) } catch (e: Exception) { Log.w(TAG, "DND toggle failed", e) }
    }

    // ── Brightness helpers ────────────────────────────────────────────────────

    private fun getBrightness(): Int = try {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    } catch (_: Settings.SettingNotFoundException) { 127 }

    private fun setBrightness(value: Int) {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName"))
                .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            return
        }
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
    }

    // ── Brightness slider (QS pill style) ────────────────────────────────────

    private fun makeBrightnessSliderRow(
        icon: String,
        initial: Int, min: Int, max: Int,
        pal: Palette,
        onChange: (Int) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
        }
        row.addView(TextView(this).apply {
            text = icon
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(pal.labelVariant)
            typeface = iconTypeface
            layoutParams = LinearLayout.LayoutParams(dp(32), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        row.addView(makeM3Slider(pal, min.toFloat(), max.toFloat(), initial.toFloat()) { v ->
            onChange(v.toInt())
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        })
        return row
    }

    /** Material 3 slider with a thick (expressive-style) track, no value label. */
    private fun makeM3Slider(
        pal: Palette, from: Float, to: Float, initial: Float,
        onChange: (Float) -> Unit
    ): Slider = Slider(pal.ctx).apply {
        valueFrom = from
        valueTo = to
        stepSize = 0f
        value = initial.coerceIn(from, to)
        labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
        trackHeight = dp(16)
        trackActiveTintList = ColorStateList.valueOf(pal.roles.primary)
        trackInactiveTintList = ColorStateList.valueOf(pal.roles.secondaryContainer)
        thumbTintList = ColorStateList.valueOf(pal.roles.primary)
        haloRadius = 0
        isTickVisible = false
        thumbHeight = dp(32)
        addOnChangeListener { _, v, fromUser -> if (fromUser) onChange(v) }
    }

    // ── Slider row ────────────────────────────────────────────────────────────

    private fun makeSliderRow(
        icon: String,
        initial: Int, min: Int, max: Int,
        iconColor: Int,
        accentColor: Int,
        trackBgColor: Int,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        row.addView(TextView(this).apply {
            text = icon
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(iconColor)
            typeface = iconTypeface
            layoutParams = LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        val trackH = dp(10)
        val r = trackH / 2f
        val bgGd = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = r; setColor(trackBgColor)
            setSize(-1, trackH)
        }
        val fillGd = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = r; setColor(accentColor)
            setSize(-1, trackH)
        }
        val trackDrawable = LayerDrawable(arrayOf(bgGd, ClipDrawable(fillGd, Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        val seekBar = SeekBar(this).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, max - min)
            progressDrawable = trackDrawable
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            splitTrack = false
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                marginStart = dp(6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChange(progress + min)
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        row.addView(seekBar)
        return row
    }

    // ── App cell ──────────────────────────────────────────────────────────────

    private fun makeAppCell(
        pkg: String, name: String, icon: Drawable,
        labelColor: Int = Color.WHITE, showLabel: Boolean = true,
        isHighlighted: Boolean = false,
        pal: Palette? = null,
        onClick: () -> Unit = { launch(pkg) }
    ): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (isHighlighted && pal != null) {
                // First search result (launched on IME "Go"): M3 secondary-container highlight.
                background = GradientDrawable().apply {
                    setColor(pal.roles.secondaryContainer)
                    cornerRadius = dp(16).toFloat()
                }
            } else if (pal != null) {
                foreground = rippleBackground(pal.ctx)
            }
            setOnClickListener { onClick() }
            setOnLongClickListener { showAppContextMenu(pkg, name, it); true }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        animate().withLayer().scaleX(0.85f).scaleY(0.85f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        animate().withLayer().scaleX(1f).scaleY(1f).setDuration(160)
                            .setInterpolator(OvershootInterpolator(2f)).start()
                }
                false
            }
        }
        cell.addView(ImageView(this).apply {
            setImageDrawable(icon)
            val size = dp(48)
            layoutParams = LinearLayout.LayoutParams(size, size)
            scaleType = ImageView.ScaleType.FIT_CENTER
        })
        if (showLabel) {
            cell.addView(TextView(this).apply {
                text = name
                if (pal != null) m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelMedium, labelColor)
                setTextColor(if (isHighlighted && pal != null) pal.roles.onSecondaryContainer else labelColor)
                textSize = 11f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(5) }
            })
        }
        return cell
    }

    private fun launch(pkg: String) {
        hidePanel()
        doLaunch(pkg)
    }

    private fun doLaunch(pkg: String, floating: Boolean = overlayPrefs().let { it.freeformWindows && it.freeformOnTap }) {
        vibrate()
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            Log.w(TAG, "No launch intent for $pkg")
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(this, "Can't open this app", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val launchFullscreen = {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch $pkg", e)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(this, "Failed to launch app", Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (floating && tryShizukuFreeformLaunch(intent) {
                Handler(Looper.getMainLooper()).post { launchFullscreen() }
            }) return
        launchFullscreen()
    }

    private fun readGlobalSetting(key: String): String {
        val proc = Shizuku.newProcess(arrayOf("settings", "get", "global", key), null, null)
        val out = proc.inputStream.bufferedReader().readText().trim()
        proc.waitFor()
        return out
    }

    @Synchronized
    private fun enableFreeformSettings() {
        val keys = listOf("enable_freeform_support", "force_resizable_activities")
        val current = keys.associateWith { readGlobalSetting(it) }
        val prefs = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
        if (!prefs.contains(Prefs.FREEFORM_SAVED_SETTINGS)) {
            prefs.edit().putString(Prefs.FREEFORM_SAVED_SETTINGS, JSONObject(current).toString()).commit()
        }
        for ((key, value) in current) {
            if (value != "1") Shizuku.newProcess(arrayOf("settings", "put", "global", key, "1"), null, null).waitFor()
        }
    }

    // Puts the device-wide freeform flags back to what they were before we touched them.
    @Synchronized
    private fun restoreFreeformSettings() {
        val prefs = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
        val saved = prefs.getString(Prefs.FREEFORM_SAVED_SETTINGS, null) ?: return
        runCatching { Shizuku.newProcess(arrayOf("wm", "shell", "desktopmode", "active", "0"), null, null).waitFor() }
        runCatching {
            val obj = JSONObject(saved)
            for (key in obj.keys()) {
                val value = obj.getString(key)
                if (value == "1") continue
                val cmd = if (value == "null") arrayOf("settings", "delete", "global", key)
                          else arrayOf("settings", "put", "global", key, value)
                runCatching { Shizuku.newProcess(cmd, null, null).waitFor() }
            }
        }
        prefs.edit().remove(Prefs.FREEFORM_SAVED_SETTINGS).commit()
    }

    // Main thread only: freeformTitles is not thread-safe.
    private fun restoreIfNoFreeformWindows() {
        if (freeformTitles.isEmpty()) Thread { restoreFreeformSettings() }.start()
    }

    private fun tryShizukuFreeformLaunch(intent: Intent, onFailed: () -> Unit): Boolean {
        try {
            if (!Shizuku.pingBinder()) {
                Log.w(TAG, "Shizuku: binder not available")
                return false
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "Shizuku: permission not granted — enable freeform in settings to trigger auth")
                return false
            }
            val component = intent.component?.flattenToString()
            val pkg = intent.component?.packageName
            if (component == null || pkg == null) {
                Log.w(TAG, "Shizuku: null component for $intent")
                return false
            }
            Log.d(TAG, "Shizuku: launching $component in freeform")
            Thread {
                try {
                    enableFreeformSettings()
                    val proc = Shizuku.newProcess(
                        arrayOf("am", "start", "--windowingMode", "5", "-n", component),
                        null, null
                    )
                    val exit = proc.waitFor()
                    val err = proc.errorStream.bufferedReader().readText()
                    Log.d(TAG, "Shizuku: am start exit=$exit err='$err'")
                    if (exit != 0) {
                        Handler(Looper.getMainLooper()).post { restoreIfNoFreeformWindows() }
                        onFailed()
                    } else {
                        var taskInfo: Triple<Int, Int, Rect>? = null
                        for (attempt in 0 until 4) {
                            Thread.sleep(500)
                            taskInfo = findFreeformTask(pkg)
                            if (taskInfo != null) break
                        }
                        Log.d(TAG, "Shizuku: freeform task for $pkg = $taskInfo")
                        if (taskInfo != null) {
                            val (taskId, rootTaskId, bounds) = taskInfo
                            Shizuku.newProcess(arrayOf("am", "task", "resizeable", "$taskId", "2"), null, null).waitFor()
                            // Move into desktop windowing so tapping a background fullscreen app
                            // just unfocuses this task rather than finishing its activity.
                            runCatching {
                                Shizuku.newProcess(arrayOf("wm", "shell", "desktopmode", "moveToDesktop", "$taskId"), null, null).waitFor()
                            }.onFailure { Log.w(TAG, "desktopmode moveToDesktop unavailable: ${it.message}") }
                            Handler(Looper.getMainLooper()).post {
                                freeformComponents[taskId] = component
                                freeformRootTasks[taskId] = rootTaskId
                                attachFreeformChrome(taskId, pkg, bounds)
                            }
                        } else {
                            Handler(Looper.getMainLooper()).post { restoreIfNoFreeformWindows() }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Shizuku freeform process failed: ${e.message}")
                    Handler(Looper.getMainLooper()).post { restoreIfNoFreeformWindows() }
                    onFailed()
                }
            }.start()
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Shizuku freeform launch failed: ${e.message}")
            return false
        }
    }

    // ── Freeform Chrome ───────────────────────────────────────────────────────

    private fun findFreeformTask(pkg: String): Triple<Int, Int, Rect>? = try {
        val proc = Shizuku.newProcess(arrayOf("am", "stack", "list"), null, null)
        val output = proc.inputStream.bufferedReader().readText()
        proc.waitFor()
        val blocks = output.split(Regex("(?=RootTask id=)"))
        var result: Triple<Int, Int, Rect>? = null
        for (block in blocks) {
            if (!block.contains("mWindowingMode=freeform")) continue
            val taskLine = block.lines().firstOrNull { it.contains("taskId=") && it.contains(pkg) } ?: continue
            val tid = Regex("""taskId=(\d+)""").find(taskLine)?.groupValues?.get(1)?.toInt() ?: continue
            val rid = Regex("""RootTask id=(\d+)""").find(block)?.groupValues?.get(1)?.toInt() ?: tid
            val bm  = Regex("""bounds=\[(\d+),(\d+)\]\[(\d+),(\d+)\]""").find(taskLine) ?: continue
            result = Triple(tid, rid, Rect(bm.groupValues[1].toInt(), bm.groupValues[2].toInt(),
                                           bm.groupValues[3].toInt(), bm.groupValues[4].toInt()))
        }
        result
    } catch (e: Exception) { Log.w(TAG, "findFreeformTask: ${e.message}"); null }

    private fun attachFreeformChrome(taskId: Int, pkg: String, bounds: Rect) {
        if (freeformTitles.containsKey(taskId)) return
        val appName = try { packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        val appIcon: Drawable? = try { packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }
        val titleH  = dp(44)
        val resizeSz = dp(32)
        val chromeLight = pillPrefs().theme == "light"
        val (chromeCtx, cr) = m3(chromeLight)
        val chromeFg = cr.onSurface

        // Title bar (M3 surface-container-highest, top corners rounded)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            elevation = dp(3).toFloat()
            background = GradientDrawable().apply {
                setColor(ColorUtils.setAlphaComponent(cr.surfaceContainerHighest, 240))
                val r = dp(16).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        fun chromeIconButton(glyph: String, desc: String, onClick: () -> Unit) =
            TextView(this).apply {
                text = glyph; typeface = iconTypeface; textSize = 20f; gravity = Gravity.CENTER
                setTextColor(cr.onSurfaceVariant)
                contentDescription = desc
                background = rippleBackground(chromeCtx, borderless = true)
                isClickable = true; isFocusable = true
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                setOnClickListener { onClick() }
            }
        appIcon?.let {
            bar.addView(ImageView(this).apply {
                setImageDrawable(it)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
                scaleType = ImageView.ScaleType.FIT_CENTER
            })
        }
        bar.addView(TextView(this).apply {
            text = appName
            m3Text(chromeCtx, com.google.android.material.R.style.TextAppearance_Material3_TitleSmall, chromeFg)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        bar.addView(chromeIconButton("\ue5d0", "Fullscreen") {
                val component = freeformComponents[taskId]
                removeFreeformChrome(taskId)
                Thread {
                    runCatching {
                        if (component != null) {
                            Shizuku.newProcess(arrayOf("am", "start", "--windowingMode", "1", "-n", component), null, null).waitFor()
                        }
                    }
                }.start()
        })
        bar.addView(chromeIconButton("\ue5cd", "Close") {
                val rootTaskId = freeformRootTasks[taskId] ?: taskId
                removeFreeformChrome(taskId)
                // Same as swiping the task away in Recents; force-stop would kill the app and lose state.
                Thread { runCatching { Shizuku.newProcess(arrayOf("am", "stack", "remove", "$rootTaskId"), null, null).waitFor() } }.start()
        })

        val tp = WindowManager.LayoutParams(
            bounds.width(), titleH, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.START or Gravity.TOP; x = bounds.left; y = bounds.top - titleH }
        wm.addView(bar, tp)

        var dX = 0f; var dY = 0f; var dL = 0; var dT = 0
        bar.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    Thread { runCatching { Shizuku.newProcess(
                        arrayOf("wm", "shell", "desktopmode", "moveTaskToFront", "$taskId"),
                        null, null).waitFor() } }.start()
                    dX = ev.rawX; dY = ev.rawY
                    val b = freeformBounds[taskId] ?: bounds; dL = b.left; dT = b.top; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - dX).toInt(); val dy = (ev.rawY - dY).toInt()
                    freeformTitleParams[taskId]?.let  { p -> p.x = dL + dx; p.y = dT - titleH + dy; runCatching { wm.updateViewLayout(bar, p) } }
                    freeformResizeParams[taskId]?.let { p ->
                        val b = freeformBounds[taskId] ?: return@let
                        p.x = dL + dx + b.width() - resizeSz; p.y = dT + dy + b.height() - resizeSz
                        freeformResizes[taskId]?.let { rv -> runCatching { wm.updateViewLayout(rv, p) } }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = (ev.rawX - dX).toInt(); val dy = (ev.rawY - dY).toInt()
                    val b = freeformBounds[taskId] ?: return@setOnTouchListener true
                    val nb = Rect(dL + dx, dT + dy, dL + dx + b.width(), dT + dy + b.height())
                    freeformBounds[taskId] = nb
                    freeformTitleParams[taskId]?.let  { p -> p.x = nb.left; p.y = nb.top - titleH; runCatching { wm.updateViewLayout(bar, p) } }
                    freeformResizeParams[taskId]?.let { p ->
                        p.x = nb.right - resizeSz; p.y = nb.bottom - resizeSz
                        freeformResizes[taskId]?.let { rv -> runCatching { wm.updateViewLayout(rv, p) } }
                    }
                    Thread { runCatching { Shizuku.newProcess(arrayOf("am", "task", "resize", "$taskId",
                        "${nb.left}", "${nb.top}", "${nb.right}", "${nb.bottom}"), null, null).waitFor() } }.start()
                    true
                }
                else -> false
            }
        }

        // Resize handle
        val rh = View(this).apply {
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ColorUtils.setAlphaComponent(cr.primary, 200)) }
        }
        val rp = WindowManager.LayoutParams(
            resizeSz, resizeSz, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.START or Gravity.TOP; x = bounds.right - resizeSz; y = bounds.bottom - resizeSz }
        wm.addView(rh, rp)

        var rX = 0f; var rY = 0f; var rR = 0; var rB = 0
        rh.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    rX = ev.rawX; rY = ev.rawY
                    val b = freeformBounds[taskId] ?: return@setOnTouchListener false; rR = b.right; rB = b.bottom; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - rX).toInt(); val dy = (ev.rawY - rY).toInt()
                    freeformResizeParams[taskId]?.let { p -> p.x = rR + dx - resizeSz; p.y = rB + dy - resizeSz; runCatching { wm.updateViewLayout(rh, p) } }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = (ev.rawX - rX).toInt(); val dy = (ev.rawY - rY).toInt()
                    val b = freeformBounds[taskId] ?: return@setOnTouchListener true
                    val minPx = dp(220)
                    val nb = Rect(b.left, b.top, maxOf(b.left + minPx, rR + dx), maxOf(b.top + minPx, rB + dy))
                    freeformBounds[taskId] = nb
                    freeformTitleParams[taskId]?.let  { p -> p.width = nb.width(); p.x = nb.left; runCatching { wm.updateViewLayout(bar, p) } }
                    freeformResizeParams[taskId]?.let { p -> p.x = nb.right - resizeSz; p.y = nb.bottom - resizeSz; runCatching { wm.updateViewLayout(rh, p) } }
                    Thread { runCatching { Shizuku.newProcess(arrayOf("am", "task", "resize", "$taskId",
                        "${nb.left}", "${nb.top}", "${nb.right}", "${nb.bottom}"), null, null).waitFor() } }.start()
                    true
                }
                else -> false
            }
        }

        freeformTitles[taskId]       = bar
        freeformTitleParams[taskId]  = tp
        freeformResizes[taskId]      = rh
        freeformResizeParams[taskId] = rp
        freeformBounds[taskId]       = bounds
        if (freeformTitles.size == 1) {
            chromePollHandler.postDelayed(chromePollRunnable, 2000)
            // Enable desktop mode globally as a fallback; keeps freeform tasks alive
            // when a fullscreen app takes focus (moveToDesktop per-task may not exist on all builds).
            Thread { runCatching { Shizuku.newProcess(arrayOf("wm", "shell", "desktopmode", "active", "1"), null, null).waitFor() } }.start()
        }
    }

    private fun removeFreeformChrome(taskId: Int) {
        freeformTitles.remove(taskId)?.let       { runCatching { wm.removeView(it) } }
        freeformResizes.remove(taskId)?.let      { runCatching { wm.removeView(it) } }
        freeformTitleParams.remove(taskId)
        freeformResizeParams.remove(taskId)
        freeformBounds.remove(taskId)
        freeformComponents.remove(taskId)
        freeformRootTasks.remove(taskId)
        if (freeformTitles.isEmpty()) {
            chromePollHandler.removeCallbacks(chromePollRunnable)
            Thread { restoreFreeformSettings() }.start()
        }
    }

    private fun pollFreeformTasks() {
        if (freeformTitles.isEmpty()) return
        val ids = freeformTitles.keys.toList()
        val bounds = ids.mapNotNull { id -> freeformBounds[id]?.let { id to Rect(it) } }.toMap()
        Thread {
            try {
                val proc = Shizuku.newProcess(arrayOf("am", "stack", "list"), null, null)
                val output = proc.inputStream.bufferedReader().readText()
                proc.waitFor()
                val gone = mutableListOf<Int>()
                val behind = mutableListOf<Int>()
                for (id in ids) {
                    val line = output.lines().firstOrNull { it.contains("taskId=$id ") || it.endsWith("taskId=$id") }
                    if (line == null) gone.add(id)
                    else if (!line.contains("visible=false")) freeformBehindTasks.remove(id)
                    else if (freeformBehindTasks.add(id)) behind.add(id)
                }
                freeformBehindTasks.removeAll(gone.toSet())
                if (gone.isNotEmpty()) Handler(Looper.getMainLooper()).post { gone.forEach { removeFreeformChrome(it) } }
                for (id in behind) {
                    val b = bounds[id] ?: continue
                    runCatching { Shizuku.newProcess(arrayOf("am", "task", "resizeable", "$id", "2"), null, null).waitFor() }
                    runCatching { Shizuku.newProcess(arrayOf("am", "task", "resize", "$id",
                        "${b.left}", "${b.top}", "${b.right}", "${b.bottom}"), null, null).waitFor() }
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun showAppContextMenu(pkg: String, name: String, anchor: View) {
        hideContextMenu()
        val prefs = pillPrefs()
        val pal = palette(prefs, 255)

        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val dm = resources.displayMetrics
        val menuW = dp(180)
        var mx = loc[0] + anchor.width / 2 - menuW / 2
        var my = loc[1] + anchor.height / 2
        mx = mx.coerceIn(dp(8), dm.widthPixels - menuW - dp(8))
        my = my.coerceIn(dp(8), dm.heightPixels - dp(140))

        // M3 menu: surface-container card, extra-small padding, 48dp items.
        val menuItems = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val menu = MaterialCardView(pal.ctx).apply {
            setCardBackgroundColor(pal.panelBg)
            radius = dp(4).toFloat()
            cardElevation = dp(3).toFloat()
            strokeWidth = 0
            addView(menuItems)
        }
        menuItems.addView(TextView(this).apply {
            text = name
            m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_LabelLarge, pal.labelVariant)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        menuItems.addView(divider(pal) { setMargins(0, dp(4), 0, dp(4)) })
        fun item(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            m3Text(pal.ctx, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, pal.label)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true; isFocusable = true
            background = rippleBackground(pal.ctx)
            setOnClickListener { hideContextMenu(); action() }
        }
        val o = overlayPrefs()
        val openLabel = when {
            !o.freeformWindows -> "Open"
            o.freeformOnTap -> "Open in Fullscreen"
            else -> "Open Floating"
        }
        menuItems.addView(item(openLabel) { doLaunch(pkg, o.freeformWindows && !o.freeformOnTap) })

        val container = FrameLayout(this).apply {
            setOnClickListener { hideContextMenu() }
            addView(menu, FrameLayout.LayoutParams(menuW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = mx; topMargin = my
            })
        }
        wm.addView(container, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ))
        contextMenuView = container
        menu.alpha = 0f; menu.scaleX = 0.88f; menu.scaleY = 0.88f
        menu.animate().withLayer().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(180).setInterpolator(OvershootInterpolator(1.5f)).start()
    }

    private fun hideContextMenu() {
        contextMenuView?.let { runCatching { wm.removeView(it) } }
        contextMenuView = null
    }

    private fun prefetchAppData() {
        try {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            @Suppress("DEPRECATION")
            val entries = pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
                .sortedBy { it.loadLabel(pm).toString().lowercase() }
                .mapNotNull { app ->
                    val pkg = app.activityInfo.packageName
                    val name = app.loadLabel(pm).toString()
                    try {
                        val icon = pm.getApplicationIcon(pkg)
                        appIconCache[pkg] = Pair(name, icon)
                        Triple(pkg, name, icon)
                    } catch (e: Exception) { null }
                }
            cachedAllApps = entries
        } catch (e: Exception) {
            Log.e(TAG, "Prefetch failed", e)
        }
        cachedRecentApps = getRecentApps(4)
    }

    private fun loadFavorites(): List<String> {
        val json = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
            .getString(Prefs.FAVORITES, "[]") ?: "[]"
        return buildList {
            try {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) add(arr.getString(i))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse favorites JSON", e)
            }
        }
    }

    private fun getRecentApps(count: Int): List<String> {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName)
        if (mode != AppOpsManager.MODE_ALLOWED) return emptyList()
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val start = end - 7 * 24 * 60 * 60 * 1000L
        return usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
            .filter { it.packageName != packageName && it.lastTimeUsed > 0 }
            .sortedByDescending { it.lastTimeUsed }
            .map { it.packageName }
            .filter { pkg -> appIconCache.containsKey(pkg) }
            .distinct()
            .take(count)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun isSystemFullscreen(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = wm.currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.systemBars())
            insets.top == 0 && insets.bottom == 0
        } else {
            val real = resources.displayMetrics.heightPixels
            val app = DisplayMetrics().also {
                @Suppress("DEPRECATION") wm.defaultDisplay.getMetrics(it)
            }
            app.heightPixels >= real
        }
    } catch (_: Exception) { false }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("sidebar_svc", "Floating Panel", NotificationManager.IMPORTANCE_MIN)
            ch.setShowBadge(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, "sidebar_svc")
            .setContentTitle("Floating Panel")
            .setContentText("Pull-tab active on screen edge")
            .setSmallIcon(android.R.drawable.ic_menu_sort_by_size)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private inner class PullTabDrawable(
        private val highlighted: Boolean,
        private val theme: String = "dark",
        private val handleColor: String = ""
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val roles = m3(theme == "light").second
            val alpha = if (highlighted) 230 else 210
            val base = handleColor.takeIf { it.isNotEmpty() }
                ?.let { runCatching { Color.parseColor(it) }.getOrNull() }
                ?: if (highlighted) roles.primary else roles.surfaceContainerHighest
            color = ColorUtils.setAlphaComponent(base, alpha)
        }
        private val rect = RectF()
        override fun draw(canvas: Canvas) {
            rect.set(bounds)
            canvas.drawRoundRect(rect, rect.width() / 2f, rect.width() / 2f, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf; invalidateSelf() }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val TAG = "SidebarOverlayService"
    }
}

package io.github.kalesomd.hdrezka

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var rules: Rules
    private lateinit var bundledRules: Rules
    private lateinit var settings: SettingsStore
    private lateinit var resumeStore: ResumeStore
    private lateinit var playbackTracker: PlaybackTracker
    private lateinit var remoteRules: RemoteRules
    private lateinit var mirrorManager: MirrorManager
    private lateinit var updater: Updater
    private lateinit var webView: WebView
    private lateinit var errorView: View
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var configurator: WebViewConfigurator
    private lateinit var keyMapper: TvKeyMapper
    private lateinit var uiFilter: UiFilter
    private lateinit var webBridge: WebBridge
    private lateinit var menuButton: ImageButton
    private lateinit var backButton: ImageButton
    private lateinit var drawerLayer: View
    private lateinit var drawerScrim: View
    private lateinit var drawerPanel: View
    private lateinit var drawerSearch: TextView
    private lateinit var drawerResume: TextView
    private lateinit var drawerMirror: TextView
    private lateinit var drawerPlayer: TextView
    private lateinit var drawerAbout: TextView
    private lateinit var drawerUpdates: TextView
    private lateinit var drawerMainPanel: View
    private lateinit var drawerSettingsPanel: View
    private lateinit var drawerSetSeek: TextView
    private lateinit var drawerSetResume: TextView
    private lateinit var drawerSetRewind: TextView
    private lateinit var drawerSetSubtitles: TextView
    private lateinit var drawerSetMirror: TextView
    private lateinit var drawerSetAutoplay: TextView
    private lateinit var drawerSetCursor: TextView
    private lateinit var drawerSetBack: TextView
    private lateinit var cursorView: ImageView
    private var cursorX = 0f
    private var cursorY = 0f
    private var cursorInitialized = false
    private val cursorKeys = booleanArrayOf(false, false, false, false) // up, down, left, right
    private var cursorFrameScheduled = false
    private var cursorLastFrameNs = 0L
    private var cursorHoldStartNs = 0L
    private var cursorMovedThisPress = false
    private var cursorLastScrollAt = 0L
    private var cursorBlockScrollPending = false
    private var cursorBlockScrollSeq = 0
    private var cursorBlockLimitDir = 0
    private var fullscreenUiHidden = false
    private var wasFullscreenActive = false
    private var lastFullscreenActivityAt = 0L
    private var lastFullscreenWakeAt = 0L
    private var settingsOpen = false

    private var documentStartFilter = false
    private var drawerOpen = false
    private var videoPlaying = false
    private var menuRevealedByTouch = false
    private var lastFullscreenTapAt = 0L
    private var fullscreenTapX = 0f
    private var fullscreenTapY = 0f
    private var fullscreenTapMoved = false
    private var pageFullscreen = false
    private var swallowFullscreenTap = false
    private var fullscreenGestureActive = false
    private var pendingResume: ResumeEntry? = null
    private var lastMirrorSwitchElapsed = 0L
    private var updateDialog: AlertDialog? = null
    private var progressDialog: AlertDialog? = null
    private var pendingInstallFile: File? = null
    private var updateCheckInProgress = false
    private var editableFocused = false
    private var playerDialogDepth = 0

    private val hasTouchscreen: Boolean by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    private val drawerItems = mutableListOf<View>()
    private val mainDrawerItems = mutableListOf<View>()
    private val settingsDrawerItems = mutableListOf<View>()
    private var drawerIndex = 0

    private val menuHandler = Handler(Looper.getMainLooper())
    private val hideMenuRunnable = Runnable {
        menuRevealedByTouch = false
        updateMenuButton()
    }
    private val fullscreenSingleTapRunnable = Runnable {
        keyMapper.togglePlayback()
    }
    private val showMenuOnPauseRunnable = Runnable {
        videoPlaying = false
        menuRevealedByTouch = false
        updateMenuButton()
    }

    private var pageHadError = false
    private var retryResetPending = false
    private var lastBackPressAt = 0L

    // Исходник tvkeys.js кэшируем, а __tvSettings собираем заново при каждой
    // инъекции: иначе шаг перемотки и прочие настройки застревают на значении
    // первого открытия (lazy-строка считалась один раз на Activity).
    private val tvKeysSource: String by lazy {
        assets.open(TV_KEYS_ASSET).bufferedReader().use { it.readText() }
    }

    private fun tvKeysJs(): String =
        "window.__tvSettings=${jsSettings()};window.__tvKeysSource=true;\n$tvKeysSource"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        resumeStore = ResumeStore(this)
        playbackTracker = PlaybackTracker(resumeStore)
        remoteRules = RemoteRules(this)
        bundledRules = Rules.load(this)
        rules = remoteRules.loadCached(bundledRules.remoteRulesSha256) ?: bundledRules
        updater = Updater(this)
        mirrorManager = MirrorManager(
            startUrl = rules.startUrl,
            mirrors = rules.mirrors,
            allowedHosts = rules.allowedHosts,
            mirrorMode = { settings.mirrorMode },
            lastMirror = { settings.lastMirror },
            saveLastMirror = { settings.lastMirror = it },
        )

        setContentView(R.layout.activity_main)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        webView = findViewById(R.id.web_view)
        cursorView = findViewById(R.id.cursor_view)
        errorView = findViewById(R.id.error_view)
        fullscreenContainer = findViewById(R.id.fullscreen_container)
        menuButton = findViewById(R.id.menu_button)
        backButton = findViewById(R.id.back_button)
        backButton.setOnClickListener {
            if (drawerOpen) closeDrawer() else handleBack()
        }
        drawerLayer = findViewById(R.id.drawer_layer)
        drawerScrim = findViewById(R.id.drawer_scrim)
        drawerPanel = findViewById(R.id.drawer_panel)
        drawerSearch = findViewById(R.id.drawer_search)
        drawerResume = findViewById(R.id.drawer_resume)
        drawerMirror = findViewById(R.id.drawer_mirror)
        drawerPlayer = findViewById(R.id.drawer_player)
        drawerAbout = findViewById(R.id.drawer_about)
        drawerUpdates = findViewById(R.id.drawer_updates)
        setupDrawer()
        updateResumeItem()

        keyMapper = TvKeyMapper(webView, settings) { showKeyboard() }
        val adBlocker = AdBlocker(rules.adBlock)
        configurator = WebViewConfigurator(webView, fullscreenContainer, rules, adBlocker)
        uiFilter = UiFilter(this, rules)
        documentStartFilter = uiFilter.register(webView)
        webBridge = WebBridge(
            webView = webView,
            origins = contentOrigins(),
            onPlaybackChanged = { playing -> onPlaybackChanged(playing) },
            onFullscreenToggle = { toggleFullscreenFromPage() },
            onFullscreenState = { fullscreen ->
                pageFullscreen = fullscreen
                updateCursorVisibility()
            },
            onProgress = { progress ->
                if (settings.resumeEnabled) playbackTracker.onProgress(progress)
            },
            onFocusMenu = { focusMenuButton() },
            onPlayerMenu = { showPlayerDialog() },
            onSeekDialog = { openSeekDialog() },
            onSubtitlesMenu = { showSubtitlesDialog() },
            onPrepareSubtitles = {
                webView.evaluateJavascript(
                    "window.__tvPrepareSubtitles && window.__tvPrepareSubtitles();",
                    null,
                )
            },
            onEditableFocus = { focused ->
                editableFocused = focused
                updateCursorVisibility()
            },
        )
        webBridge.install()
        configurator.jsPromptHandler = { message, url -> webBridge.handlePrompt(message, url) }

        configurator.onPageStarted = {
            pageHadError = false
            hideError()
            resetMenuForPage()
            cursorBlockScrollSeq++
            cursorBlockScrollPending = false
            cursorBlockLimitDir = 0
            if (!documentStartFilter) uiFilter.inject(webView)
        }
        configurator.onPageError = { error, url -> onPageError(error.errorCode, url) }
        configurator.onHttpError = { code, url -> onPageError(-code, url) }
        configurator.onPageFinished = { url ->
            if (!pageHadError) hideError()
            mirrorManager.onSuccess(url)
            if (retryResetPending && url != ABOUT_BLANK) {
                retryResetPending = false
                // Промежуточный about:blank нужен, чтобы WebView пересчитал
                // масштаб страницы после ошибки сети; его запись в истории убираем.
                webView.clearHistory()
            }
            if (!documentStartFilter) uiFilter.inject(webView)
            webView.evaluateJavascript(tvKeysJs(), null)
            applyJsSettings()
            applyPendingResume(url)
            updateResumeItem()
            updateDrawerLabels()
            updateBackButton()
        }
        configurator.configure()

        findViewById<Button>(R.id.error_retry).setOnClickListener {
            hideError()
            mirrorManager.cancelStartup()
            val target = webView.url ?: rules.startUrl
            retryResetPending = true
            webView.loadUrl(ABOUT_BLANK)
            webView.post { webView.loadUrl(target) }
        }
        findViewById<Button>(R.id.error_mirrors).setOnClickListener {
            showMirrorDialog(webView.url)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawerOpen) {
                    closeDrawer()
                    return
                }
                handleBack()
            }
        })

        webView.post { updateCursorVisibility() }
        menuHandler.postDelayed(cursorHoverRunnable, CURSOR_HOVER_INTERVAL_MS)
        menuHandler.postDelayed(fullscreenUiRunnable, FULLSCREEN_WATCH_INTERVAL_MS)

        remoteRules.fetchAsync(bundledRules.remoteRulesUrl, bundledRules.remoteRulesSha256)

        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) checkForUpdates(force = false)
        }, UPDATE_CHECK_DELAY_MS)

        if (savedInstanceState == null) {
            mirrorManager.beginStartup()
            val resume = if (settings.resumeEnabled) resumeStore.latest() else null
            if (resume != null && settings.autoplayResume) {
                pendingResume = resume
                mirrorManager.rememberAttempt(resume.url)
                webView.loadUrl(resume.url)
            } else {
                webView.loadUrl(mirrorManager.initialUrl())
                if (resume != null) showResumePrompt(resume)
            }
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (errorView.isVisible) return super.dispatchKeyEvent(event)
        // В открытом меню фокус ходит по пунктам детерминированно.
        if (drawerOpen) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && settingsOpen &&
                    event.repeatCount == 0
                ) {
                    showMainSection()
                    return true
                }
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        moveDrawerFocus(1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        moveDrawerFocus(-1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    -> {
                        if (event.repeatCount == 0) {
                            drawerItems.getOrNull(drawerIndex)?.performClick()
                        }
                        return true
                    }
                }
            }
            return super.dispatchKeyEvent(event)
        }

        // Режим курсора: D-pad плавно двигает курсор по экрану (покадрово,
        // без ускорения и инерции), OK кликает в нём. В fullscreen курсор
        // тоже работает; бездействие скрывает все элементы, движение — будит.
        // Работа в fullscreen без курсора (или любая клавиша): показываем
        // скрытые элементы и продлеваем таймер бездействия.
        if (isFullscreenActive() && event.action == KeyEvent.ACTION_DOWN &&
            !cursorModeActive()) {
            noteFullscreenActivity()
        }

        if (cursorModeActive()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        noteFullscreenActivity()
                        if (!anyCursorKey()) cursorMovedThisPress = false
                        if (!anyCursorKey()) cursorBlockLimitDir = 0
                        setCursorDirection(event.keyCode, true)
                        return true
                    } else if (event.action == KeyEvent.ACTION_UP) {
                        val wasPressed = setCursorDirection(event.keyCode, false)
                        if (wasPressed && !anyCursorKey()) {
                            // Очень короткое нажатие (короче кадра): сдвигаем
                            // курсор на минимальный шаг, чтобы тап не пропал.
                            if (!cursorMovedThisPress) {
                                tapStepCursor(event.keyCode)
                            }
                            cursorMovedThisPress = false
                            // Если клавишу отпустили ровно у края и кадр движения
                            // не сработал, перелистнуть блок нужно сейчас.
                            if (!isFullscreenActive()) {
                                val maxY = (webView.height - 1).coerceAtLeast(0).toFloat()
                                if (cursorY >= maxY && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                                    !cursorBlockScrollPending && cursorBlockLimitDir != 1) {
                                    requestCursorBlockScroll(1)
                                } else if (cursorY <= 0f && event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                                    !cursorBlockScrollPending && cursorBlockLimitDir != -1) {
                                    requestCursorBlockScroll(-1)
                                }
                            }
                            if (!isFullscreenActive()) checkCursorHover()
                        }
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                -> {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        noteFullscreenActivity()
                        clickAtCursor()
                        return true
                    }
                    if (event.action == KeyEvent.ACTION_UP) return true
                }
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            // Отпускание клавиши при уже неактивном курсоре — просто гасим
            // возможное направление, чтобы движение не «залипло».
            setCursorDirection(event.keyCode, false)
        }

        // Нативный фокус на иконке меню: OK открывает меню. Любая стрелка
        // возвращает фокус в страницу — на пультах без кнопки «Настройки»
        // это единственный вход в меню, и из него нужно уметь выйти.
        if (menuButton.hasFocus()) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                event.keyCode in intArrayOf(
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_BACK,
                )
            ) {
                webView.requestFocus()
                webView.evaluateJavascript(
                    "(window.__tvFocusContent && window.__tvFocusContent()) || false",
                    null,
                )
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_INFO,
                KeyEvent.KEYCODE_SETTINGS,
                -> {
                    if (drawerOpen) {
                        showSettingsSection()
                    } else {
                        openDrawer(startInSettings = true)
                    }
                    return true
                }
            }
        }

        if (configurator.isFullscreen && event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    -> {
                        keyMapper.togglePlayback()
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        keyMapper.seek(-settings.seekStepSeconds)
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        keyMapper.seek(settings.seekStepSeconds)
                        return true
                    }

                    // В полноэкранном видео стрелки вверх/вниз не листают страницу.
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    -> return true
                }
            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
                return true
            }
        }

        // Фокус в поле ввода: отдаём клавиши экранной клавиатуре,
        // иначе D-pad/OK уводили бы фокус со страницы и клавиатура закрывалась.
        if (editableFocused) {
            if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
                webView.evaluateJavascript(
                    "(function(){var a=document.activeElement;if(a&&a.blur)a.blur();})()",
                    null,
                )
                getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(webView.windowToken, 0)
                editableFocused = false
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        if (keyMapper.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (swallowFullscreenTap) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                swallowFullscreenTap = false
            }
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            onScreenTouched()
            if (isFullscreenActive()) noteFullscreenActivity()
        }

        if (isFullscreenActive()) {
            val bottomZone = ev.y > resources.displayMetrics.heightPixels * FULLSCREEN_CONTROLS_ZONE
            val onMenuButton = menuButton.isVisible && isInsideView(menuButton, ev.x, ev.y)
            val startGesture = ev.actionMasked == MotionEvent.ACTION_DOWN && !bottomZone && !onMenuButton

            if (fullscreenGestureActive || startGesture) {
                if (startGesture) fullscreenGestureActive = true
                handleFullscreenGesture(ev)
                val consume = fullscreenGestureActive || swallowFullscreenTap
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    fullscreenGestureActive = false
                }
                if (consume) return true
            }
        }

        return super.dispatchTouchEvent(ev)
    }

    private fun isFullscreenActive(): Boolean = configurator.isFullscreen || pageFullscreen

    private fun exitFullscreenInternal() {
        if (configurator.isFullscreen) {
            configurator.exitFullscreen()
        } else {
            webView.evaluateJavascript(
                "if(document.exitFullscreen)document.exitFullscreen();",
                null,
            )
        }
    }

    /**
     * В нативном fullscreen касания не доходят до JS, поэтому жесты
     * (тап — пауза/плей, двойной тап — выход) считаем здесь.
     */
    private fun handleFullscreenGesture(ev: MotionEvent) {
        if (drawerOpen) return
        if (menuButton.isVisible && isInsideView(menuButton, ev.x, ev.y)) {
            lastFullscreenTapAt = 0
            return
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (ev.y > resources.displayMetrics.heightPixels * FULLSCREEN_CONTROLS_ZONE) {
                    lastFullscreenTapAt = 0
                    return
                }
                fullscreenTapX = ev.x
                fullscreenTapY = ev.y
                fullscreenTapMoved = false

                val now = SystemClock.elapsedRealtime()
                if (now - lastFullscreenTapAt in 1..DOUBLE_TAP_MS) {
                    lastFullscreenTapAt = 0
                    menuHandler.removeCallbacks(fullscreenSingleTapRunnable)
                    swallowFullscreenTap = true
                    exitFullscreenInternal()
                } else {
                    lastFullscreenTapAt = now
                    menuHandler.removeCallbacks(fullscreenSingleTapRunnable)
                    menuHandler.postDelayed(fullscreenSingleTapRunnable, SINGLE_TAP_DELAY_MS)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(ev.x - fullscreenTapX) + Math.abs(ev.y - fullscreenTapY) > TAP_SLOP_PX) {
                    fullscreenTapMoved = true
                    menuHandler.removeCallbacks(fullscreenSingleTapRunnable)
                }
            }

            MotionEvent.ACTION_UP -> {
                if (fullscreenTapMoved) lastFullscreenTapAt = 0
            }
        }
    }

    private fun isInsideView(view: View, x: Float, y: Float): Boolean {
        val rect = android.graphics.Rect()
        return view.getGlobalVisibleRect(rect) && rect.contains(x.toInt(), y.toInt())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        if (::updater.isInitialized) {
            val file = pendingInstallFile
            if (file != null && updater.canInstallPackages()) {
                pendingInstallFile = null
                updater.install(this, file)
            }
        }
    }

    override fun onPause() {
        clearCursorDirections()
        webView.evaluateJavascript("window.__tvSendProgress&&window.__tvSendProgress(true);", null)
        webView.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        menuHandler.removeCallbacksAndMessages(null)
        if (configurator.isFullscreen) configurator.exitFullscreen()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    /* ---------- Боковое меню (FR-10) ---------- */

    private fun setupDrawer() {
        findViewById<TextView>(R.id.drawer_version).text =
            getString(R.string.menu_version, BuildConfig.VERSION_NAME)

        menuButton.setOnClickListener {
            if (drawerOpen) closeDrawer() else openDrawer()
        }
        drawerScrim.setOnClickListener { closeDrawer() }

        val search = findViewById<View>(R.id.drawer_search)
        val home = findViewById<View>(R.id.drawer_home)
        val settingsItem = findViewById<View>(R.id.drawer_settings)
        val mirrorItem = findViewById<View>(R.id.drawer_mirror)
        val playerItem = findViewById<View>(R.id.drawer_player)
        val refresh = findViewById<View>(R.id.drawer_refresh)
        val back = findViewById<View>(R.id.drawer_back)
        val about = findViewById<View>(R.id.drawer_about)
        val updates = findViewById<View>(R.id.drawer_updates)
        val exit = findViewById<View>(R.id.drawer_exit)
        drawerMainPanel = findViewById(R.id.drawer_main_panel)
        drawerSettingsPanel = findViewById(R.id.drawer_settings_panel)
        drawerSetSeek = findViewById(R.id.drawer_set_seek)
        drawerSetResume = findViewById(R.id.drawer_set_resume)
        drawerSetRewind = findViewById(R.id.drawer_set_rewind)
        drawerSetSubtitles = findViewById(R.id.drawer_set_subtitles)
        drawerSetMirror = findViewById(R.id.drawer_set_mirror)
        drawerSetAutoplay = findViewById(R.id.drawer_set_autoplay)
        drawerSetCursor = findViewById(R.id.drawer_set_cursor)
        drawerSetBack = findViewById(R.id.drawer_set_back)

        mainDrawerItems.clear()
        mainDrawerItems.addAll(
            listOf(
                drawerResume, search, home, settingsItem, mirrorItem, playerItem,
                refresh, back, about, updates, exit,
            ),
        )
        settingsDrawerItems.clear()
        settingsDrawerItems.addAll(
            listOf(
                drawerSetSeek, drawerSetResume, drawerSetRewind, drawerSetSubtitles,
                drawerSetMirror, drawerSetAutoplay, drawerSetCursor, drawerSetBack,
            ),
        )
        drawerItems.clear()
        drawerItems.addAll(mainDrawerItems)

        drawerResume.setOnClickListener {
            if (!settings.resumeEnabled) return@setOnClickListener
            val entry = resumeStore.latest() ?: return@setOnClickListener
            closeDrawer()
            startResume(entry)
        }
        search.setOnClickListener {
            closeDrawer()
            showSearchDialog()
        }
        home.setOnClickListener {
            closeDrawer()
            webView.loadUrl(rules.startUrl)
        }
        settingsItem.setOnClickListener {
            showSettingsSection()
        }
        drawerSetSeek.setOnClickListener { cycleSetting(SETTING_SEEK) }
        drawerSetResume.setOnClickListener { cycleSetting(SETTING_RESUME) }
        drawerSetRewind.setOnClickListener { cycleSetting(SETTING_REWIND) }
        drawerSetSubtitles.setOnClickListener { cycleSetting(SETTING_SUBTITLES) }
        drawerSetMirror.setOnClickListener { cycleSetting(SETTING_MIRROR) }
        drawerSetAutoplay.setOnClickListener { cycleSetting(SETTING_AUTOPLAY) }
        drawerSetCursor.setOnClickListener { cycleSetting(SETTING_CURSOR) }
        drawerSetBack.setOnClickListener { showMainSection() }
        mirrorItem.setOnClickListener {
            closeDrawer()
            showMirrorDialog(webView.url)
        }
        playerItem.setOnClickListener {
            closeDrawer()
            showPlayerDialog()
        }
        refresh.setOnClickListener {
            closeDrawer()
            webView.reload()
        }
        back.setOnClickListener {
            closeDrawer()
            handleBack()
        }
        about.setOnClickListener {
            closeDrawer()
            showAbout()
        }
        updates.setOnClickListener {
            closeDrawer()
            checkForUpdates(force = true)
        }
        exit.setOnClickListener {
            closeDrawer()
            finish()
        }
    }

    private fun openDrawer(startInSettings: Boolean = false) {
        if (drawerOpen) return
        drawerOpen = true
        menuButton.setImageResource(R.drawable.ic_close)
        menuButton.contentDescription = getString(R.string.menu_close)
        drawerLayer.visibility = View.VISIBLE
        drawerScrim.alpha = 0f
        drawerPanel.translationX = -2_000f

        drawerPanel.post {
            if (!drawerOpen) return@post
            drawerPanel.translationX = -drawerPanel.width.toFloat()
            drawerPanel.animate()
                .translationX(0f)
                .setDuration(DRAWER_ANIM_MS)
                .start()
            drawerScrim.animate().alpha(1f).setDuration(DRAWER_ANIM_MS).start()
        }

        updateMenuButton()
        updateCursorVisibility()
        updateResumeItem()
        updateDrawerLabels()
        prepareDrawer(startInSettings)
        drawerSearch.postDelayed({
            if (drawerOpen) drawerItems.getOrNull(drawerIndex)?.requestFocus()
        }, DRAWER_ANIM_MS + 60)
    }

    private fun prepareDrawer(settingsMode: Boolean) {
        settingsOpen = settingsMode
        drawerMainPanel.visibility = if (settingsMode) View.GONE else View.VISIBLE
        drawerSettingsPanel.visibility = if (settingsMode) View.VISIBLE else View.GONE
        findViewById<View>(R.id.drawer_exit).isVisible = !settingsMode
        drawerItems.clear()
        drawerItems.addAll(if (settingsMode) settingsDrawerItems else mainDrawerItems)
        if (settingsMode) updateSettingsRows()
        drawerIndex = drawerItems.indexOfFirst { it.isVisible }.coerceAtLeast(0)
    }

    private fun showSettingsSection() {
        if (!drawerOpen) return
        prepareDrawer(true)
        drawerItems.getOrNull(drawerIndex)?.requestFocus()
    }

    private fun showMainSection() {
        if (!drawerOpen) return
        prepareDrawer(false)
        val settingsIndex = drawerItems.indexOfFirst { it.id == R.id.drawer_settings }
        if (settingsIndex >= 0) drawerIndex = settingsIndex
        drawerItems.getOrNull(drawerIndex)?.requestFocus()
    }

    private fun updateSettingsRows() {
        if (!::drawerSetSeek.isInitialized) return
        drawerSetSeek.text = getString(R.string.settings_seek_step, settings.seekStepSeconds)
        drawerSetResume.text = getString(
            R.string.settings_resume_feature,
            getString(
                if (settings.resumeEnabled) {
                    R.string.settings_feature_on
                } else {
                    R.string.settings_feature_off
                },
            ),
        )
        drawerSetRewind.isVisible = settings.resumeEnabled
        drawerSetAutoplay.isVisible = settings.resumeEnabled
        drawerSetRewind.text =
            getString(R.string.settings_resume_rewind, settings.resumeRewindSeconds)
        drawerSetSubtitles.text =
            getString(R.string.settings_subtitle_scale, settings.subtitleScale)
        drawerSetMirror.text = getString(
            R.string.settings_mirror_mode,
            getString(
                if (settings.mirrorMode == SettingsStore.MIRROR_AUTO_STARTUP) {
                    R.string.settings_mirror_auto
                } else {
                    R.string.settings_mirror_ask
                },
            ),
        )
        drawerSetAutoplay.text = getString(
            R.string.settings_autoplay,
            getString(if (settings.autoplayResume) R.string.settings_on else R.string.settings_off),
        )
        drawerSetCursor.text = getString(
            R.string.settings_cursor,
            getString(if (settings.cursorControl) R.string.settings_on else R.string.settings_off),
        )
    }

    private fun cycleSetting(which: Int) {
        when (which) {
            SETTING_SEEK -> {
                val index = SettingsStore.SEEK_STEPS.indexOf(settings.seekStepSeconds)
                    .coerceAtLeast(0)
                settings.seekStepSeconds =
                    SettingsStore.SEEK_STEPS[(index + 1) % SettingsStore.SEEK_STEPS.size]
            }
            SETTING_REWIND -> {
                val index = SettingsStore.REWIND_STEPS.indexOf(settings.resumeRewindSeconds)
                    .coerceAtLeast(0)
                settings.resumeRewindSeconds =
                    SettingsStore.REWIND_STEPS[(index + 1) % SettingsStore.REWIND_STEPS.size]
            }
            SETTING_SUBTITLES -> {
                val index = SettingsStore.SUBTITLE_SCALES.indexOf(settings.subtitleScale)
                    .coerceAtLeast(0)
                settings.subtitleScale =
                    SettingsStore.SUBTITLE_SCALES[(index + 1) % SettingsStore.SUBTITLE_SCALES.size]
            }
            SETTING_MIRROR -> {
                settings.mirrorMode =
                    if (settings.mirrorMode == SettingsStore.MIRROR_AUTO_STARTUP) {
                        SettingsStore.MIRROR_ASK
                    } else {
                        SettingsStore.MIRROR_AUTO_STARTUP
                    }
            }
            SETTING_RESUME -> {
                settings.resumeEnabled = !settings.resumeEnabled
                updateResumeItem()
            }
            SETTING_AUTOPLAY -> settings.autoplayResume = !settings.autoplayResume
            SETTING_CURSOR -> {
                settings.cursorControl = !settings.cursorControl
                updateCursorVisibility()
                if (settings.cursorControl) {
                    Toast.makeText(this, R.string.settings_cursor_hint, Toast.LENGTH_LONG).show()
                }
            }
        }
        applyJsSettings()
        updateSettingsRows()
    }

    /* ---------- Управление курсором ---------- */

    private fun cursorModeActive(): Boolean =
        settings.cursorControl && !drawerOpen && !editableFocused

    private fun updateCursorVisibility() {
        if (!::cursorView.isInitialized) return
        // Курсор лежит поверх fullscreen_container и остаётся активным в
        // полноэкранном видео; при бездействии в fullscreen скрывается вместе
        // с остальными элементами и возвращается при движении.
        val show = settings.cursorControl && !drawerOpen && !editableFocused &&
            !(fullscreenUiHidden && isFullscreenActive())
        cursorView.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            ensureCursorPosition()
            placeCursor()
        } else {
            clearCursorDirections()
        }
    }

    private fun cursorFractions(): Pair<Float, Float> {
        val w = webView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val h = webView.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        if (w <= 0 || h <= 0) return Pair(0.5f, 0.5f)
        return Pair(
            (cursorX / w).coerceIn(0f, 1f),
            (cursorY / h).coerceIn(0f, 1f),
        )
    }

    // Наведение курсором на нижнюю зону плеера (таймлайн/панель) в обычном
    // окне раскрывает скрытые контролы PlayerJS; в fullscreen контролы
    // пробуждаются любым движением курсора и скрываются после бездействия.
    private val cursorHoverRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                // Пока курсор движется, не тревожим WebView: проверка
                // наведения выполнится сразу после отпускания клавиши.
                if (!anyCursorKey()) checkCursorHover()
                menuHandler.postDelayed(this, CURSOR_HOVER_INTERVAL_MS)
            }
        }
    }

    private val fullscreenUiRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                updateFullscreenState()
                if (isFullscreenActive() && !drawerOpen && !fullscreenUiHidden &&
                    !anyCursorKey() &&
                    SystemClock.uptimeMillis() - lastFullscreenActivityAt >=
                    FULLSCREEN_IDLE_TIMEOUT_MS) {
                    hideFullscreenUi()
                }
                menuHandler.postDelayed(this, FULLSCREEN_WATCH_INTERVAL_MS)
            }
        }
    }

    private fun updateFullscreenState() {
        val active = isFullscreenActive()
        if (active == wasFullscreenActive) return
        wasFullscreenActive = active
        fullscreenUiHidden = false
        if (active) {
            lastFullscreenActivityAt = SystemClock.uptimeMillis()
        }
        updateCursorVisibility()
        updateMenuButton()
        if (::webView.isInitialized) {
            webView.evaluateJavascript(
                "window.__tvSetFullscreenUiHidden && window.__tvSetFullscreenUiHidden(false);",
                null,
            )
        }
    }

    private fun noteFullscreenActivity() {
        if (!isFullscreenActive()) return
        lastFullscreenActivityAt = SystemClock.uptimeMillis()
        if (fullscreenUiHidden) showFullscreenUi() else wakeFullscreenControls()
    }

    private fun showFullscreenUi() {
        if (!isFullscreenActive()) return
        val wasHidden = fullscreenUiHidden
        fullscreenUiHidden = false
        lastFullscreenActivityAt = SystemClock.uptimeMillis()
        updateCursorVisibility()
        updateMenuButton()
        if (wasHidden) wakeFullscreenControls(force = true)
    }

    private fun hideFullscreenUi() {
        if (!isFullscreenActive() || fullscreenUiHidden) return
        fullscreenUiHidden = true
        clearCursorDirections()
        updateCursorVisibility()
        updateMenuButton()
        if (::webView.isInitialized) {
            webView.evaluateJavascript(
                "window.__tvSetFullscreenUiHidden && window.__tvSetFullscreenUiHidden(true);",
                null,
            )
        }
    }

    private fun wakeFullscreenControls(force: Boolean = false) {
        if (!isFullscreenActive() || !::webView.isInitialized) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastFullscreenWakeAt < CURSOR_MOVE_WAKE_INTERVAL_MS) return
        lastFullscreenWakeAt = now
        val f = cursorFractions()
        webView.evaluateJavascript(
            "window.__tvFullscreenWake && window.__tvFullscreenWake(${f.first},${f.second});",
            null,
        )
    }

    private fun checkCursorHover() {
        if (!::webView.isInitialized || !::cursorView.isInitialized) return
        if (isFullscreenActive()) return
        if (!cursorModeActive() || cursorView.visibility != View.VISIBLE) return
        val f = cursorFractions()
        webView.evaluateJavascript(
            "window.__tvCursorHover && window.__tvCursorHover(${f.first},${f.second});",
            null,
        )
    }

    private fun noteCursorActivity() {
        if (!isFullscreenActive()) return
        lastFullscreenActivityAt = SystemClock.uptimeMillis()
        if (fullscreenUiHidden) showFullscreenUi() else wakeFullscreenControls()
    }

    private fun ensureCursorPosition() {
        if (cursorInitialized && webView.width > 0 && webView.height > 0) return
        val w = webView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val h = webView.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        cursorX = w / 2f
        cursorY = h / 2f
        cursorInitialized = true
    }

    private fun placeCursor() {
        // В ic_cursor.xml вершина стрелки в точке (4,2) viewport 24 при
        // размере 36dp — это (6dp,3dp) от левого верхнего угла ImageView.
        // Сдвигаем картинку так, чтобы остриё совпадало с точкой клика
        // (cursorX,cursorY): иначе клик уходит на 5×2 dp левее/выше видимой
        // вершины и мелкие ссылки трудно нажать.
        val density = resources.displayMetrics.density
        cursorView.translationX = cursorX - CURSOR_TIP_X_DP * density
        cursorView.translationY = cursorY - CURSOR_TIP_Y_DP * density
    }

    private fun setCursorDirection(keyCode: Int, pressed: Boolean): Boolean {
        val index = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 0
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            KeyEvent.KEYCODE_DPAD_LEFT -> 2
            KeyEvent.KEYCODE_DPAD_RIGHT -> 3
            else -> return false
        }
        val wasPressed = cursorKeys[index]
        if (pressed && !anyCursorKey()) {
            // Новое нажатие всегда стартует с медленной «точной» скорости;
            // разгон идёт только пока клавиша удерживается.
            cursorHoldStartNs = System.nanoTime()
            cursorBlockLimitDir = 0
        }
        cursorKeys[index] = pressed
        if (pressed && !cursorFrameScheduled) {
            cursorFrameScheduled = true
            cursorLastFrameNs = 0L
            Choreographer.getInstance().postFrameCallback(cursorFrameCallback)
        }
        return wasPressed
    }

    private fun anyCursorKey(): Boolean =
        cursorKeys[0] || cursorKeys[1] || cursorKeys[2] || cursorKeys[3]

    private fun clearCursorDirections() {
        for (i in cursorKeys.indices) cursorKeys[i] = false
        cursorLastFrameNs = 0L
        cursorHoldStartNs = 0L
        cursorBlockScrollSeq++
        cursorBlockScrollPending = false
        cursorBlockLimitDir = 0
    }

    // Плавное покадровое движение: медленный точный старт, мягкий разгон
    // при удержании, без рывков и инерции после отпускания клавиши. Шаг за
    // кадр ограничен сверху, чтобы при просадке кадров на ТВ-приставке
    // курсор не прыгал; во время движения не вызываем JS (только
    // пробуждение fullscreen с редким троттлингом), поэтому UI-поток не
    // дёргается.
    private val cursorFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            cursorFrameScheduled = false
            if (!cursorModeActive()) {
                clearCursorDirections()
                return
            }
            var dx = 0f
            var dy = 0f
            if (cursorKeys[0]) dy -= 1f
            if (cursorKeys[1]) dy += 1f
            if (cursorKeys[2]) dx -= 1f
            if (cursorKeys[3]) dx += 1f
            if (dx == 0f && dy == 0f) {
                cursorLastFrameNs = 0L
                return
            }
            // Первый кадр тоже двигает курсор (номинальный шаг 60 Гц), иначе
            // после нажатия возникает заметная пауза в один кадр.
            val dt = if (cursorLastFrameNs == 0L) CURSOR_FIRST_FRAME_DT_SEC else
                ((frameTimeNanos - cursorLastFrameNs) / 1_000_000_000f)
                    .coerceIn(0f, CURSOR_MAX_FRAME_DT_SEC)
            cursorLastFrameNs = frameTimeNanos
            if (dt > 0f) {
                val norm = if (dx != 0f && dy != 0f) 0.70710678f else 1f
                // Плавный разгон от точной скорости к крейсерской: короткие
                // подстройки у мелких ссылок идут медленно, долгое удержание
                // быстро пересекает экран. Скорость меняется покадрово без
                // скачков; после отпускания движение сразу прекращается.
                val holdSec = if (cursorHoldStartNs == 0L) 0f else
                    ((frameTimeNanos - cursorHoldStartNs).coerceAtLeast(0L) / 1_000_000_000f)
                val ramp = (holdSec / CURSOR_RAMP_SEC).coerceIn(0f, 1f)
                val speedDp = CURSOR_START_SPEED_DP_PER_SEC +
                    (CURSOR_SPEED_DP_PER_SEC - CURSOR_START_SPEED_DP_PER_SEC) * ramp
                val stepDp = minOf(
                    speedDp * dt,
                    CURSOR_MAX_FRAME_STEP_DP,
                )
                val px = stepDp * resources.displayMetrics.density * norm
                advanceCursor(dx * px, dy * px)
                cursorMovedThisPress = true
                noteCursorActivity()
            }
            cursorFrameScheduled = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun tapStepCursor(keyCode: Int) {
        val dx = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1f
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1f
            else -> 0f
        }
        val dy = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> -1f
            KeyEvent.KEYCODE_DPAD_DOWN -> 1f
            else -> 0f
        }
        if (dx == 0f && dy == 0f) return
        ensureCursorPosition()
        val px = CURSOR_TAP_STEP_DP * resources.displayMetrics.density
        advanceCursor(dx * px, dy * px)
        noteCursorActivity()
    }

    private fun advanceCursor(dxPx: Float, dyPx: Float) {
        ensureCursorPosition()
        val maxX = (webView.width - 1).coerceAtLeast(0).toFloat()
        val maxY = (webView.height - 1).coerceAtLeast(0).toFloat()
        val oldX = cursorX
        val oldY = cursorY
        val newX = (cursorX + dxPx).coerceIn(0f, maxX)
        val newY = (cursorY + dyPx).coerceIn(0f, maxY)
        val hitX = newX == oldX && dxPx != 0f
        val hitTop = newY == oldY && dyPx < 0f
        val hitBottom = newY == oldY && dyPx > 0f
        cursorX = newX
        cursorY = newY
        placeCursor()
        if (newY != oldY && dyPx != 0f) cursorBlockLimitDir = 0
        if (isFullscreenActive()) return
        if (hitX) scrollPageEdgeHorizontal(if (dxPx > 0f) 1f else -1f)
        if (hitBottom) {
            if (!cursorBlockScrollPending && cursorBlockLimitDir != 1) {
                requestCursorBlockScroll(1)
            }
        } else if (hitTop) {
            if (!cursorBlockScrollPending && cursorBlockLimitDir != -1) {
                requestCursorBlockScroll(-1)
            }
        }
    }

    // Вертикальная прокрутка страницы блоками: блок — информация, которая
    // целиком помещается в окно (window.innerHeight). При доводке курсора
    // до нижнего края документ перелистывается на следующий экранный блок;
    // после этого курсор переносится к началу нового блока (при движении
    // вверх — к концу предыдущего), и его снова можно провести по блоку.
    // Если страница уже внизу/вверху, повторные JS-вызовы не делаем.
    private fun requestCursorBlockScroll(direction: Int) {
        if (cursorBlockScrollPending || isFullscreenActive()) return
        if (!::webView.isInitialized) return
        cursorBlockScrollPending = true
        val seq = ++cursorBlockScrollSeq
        webView.evaluateJavascript(
            "(function(){try{var y=window.scrollY||window.pageYOffset||0;" +
                "var h=Math.max(1,Math.round((window.innerHeight||document.documentElement.clientHeight||0)/2));" +
                "window.scrollBy(0,${if (direction > 0) 1 else -1}*h);" +
                "var n=window.scrollY||window.pageYOffset||0;" +
                "return Math.round((n-y)*100)/100;}catch(e){return 0;}})()",
        ) { value ->
            if (seq != cursorBlockScrollSeq) return@evaluateJavascript
            cursorBlockScrollPending = false
            if (isFinishing || isDestroyed) return@evaluateJavascript
            val moved = value?.trim()?.toDoubleOrNull() ?: 0.0
            if ((direction > 0 && moved > 1.0) || (direction < 0 && moved < -1.0)) {
                val maxY = (webView.height - 1).coerceAtLeast(0).toFloat()
                cursorY = if (direction > 0) 0f else maxY
                placeCursor()
                cursorBlockLimitDir = 0
            } else {
                cursorBlockLimitDir = direction
            }
        }
    }

    private fun scrollPageEdgeHorizontal(dxSign: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - cursorLastScrollAt < CURSOR_SCROLL_INTERVAL_MS) return
        cursorLastScrollAt = now
        scrollPageBy(dxSign, 0f, 22f * resources.displayMetrics.density)
    }

    // webView.scrollBy() на 800×454 не прокручивает страницу (проверено),
    // поэтому у горизонтальных краёв экрана скроллим документ через JS — он
    // работает на всех профилях. Шаг переводим из физических пикселей в CSS
    // с разумными рамками.
    private fun scrollPageBy(dxSign: Float, dySign: Float, stepPx: Float) {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val cssStep = (stepPx * 2f / density).coerceIn(40f, 96f).toInt()
        val sx = (dxSign * cssStep).toInt()
        val sy = (dySign * cssStep).toInt()
        webView.evaluateJavascript(
            "(function(){try{window.scrollBy($sx,$sy);}catch(e){}})()",
            null,
        )
    }

    private fun clickAtCursor() {
        ensureCursorPosition()
        placeCursor()
        noteFullscreenActivity()
        val target: View = (cursorView.parent as? View) ?: webView
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0)
        target.dispatchTouchEvent(down)
        down.recycle()
        val x = cursorX
        val y = cursorY
        menuHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            val upTime = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0)
            target.dispatchTouchEvent(up)
            up.recycle()
        }, CURSOR_CLICK_DELAY_MS)
    }

    private fun moveDrawerFocus(delta: Int) {
        if (drawerItems.isEmpty()) return
        val focusedIndex = drawerItems.indexOfFirst { it.hasFocus() }
        if (focusedIndex < 0) {
            // Фокус ещё не перешёл в меню — сначала ставим его на текущий пункт,
            // иначе первый DOWN/UP перескочил бы через строку.
            drawerItems.getOrNull(drawerIndex)?.requestFocus()
            return
        }
        var index = focusedIndex
        repeat(drawerItems.size) {
            index = (index + delta).coerceIn(0, drawerItems.lastIndex)
            if (drawerItems[index].isVisible) {
                drawerIndex = index
                drawerItems[index].requestFocus()
                return
            }
        }
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        settingsOpen = false
        menuButton.setImageResource(R.drawable.ic_menu)
        menuButton.contentDescription = getString(R.string.menu_open)
        drawerPanel.animate()
            .translationX(-drawerPanel.width.toFloat())
            .setDuration(DRAWER_ANIM_MS)
            .withEndAction {
                if (!drawerOpen) drawerLayer.visibility = View.GONE
            }
            .start()
        drawerScrim.animate().alpha(0f).setDuration(DRAWER_ANIM_MS).start()
        updateMenuButton()
        updateCursorVisibility()
        webView.requestFocus()
    }

    private fun onScreenTouched() {
        if (drawerOpen) return
        if (!videoPlaying && !configurator.isFullscreen) return
        menuRevealedByTouch = true
        updateMenuButton()
        menuHandler.removeCallbacks(hideMenuRunnable)
        menuHandler.postDelayed(hideMenuRunnable, MENU_AUTO_HIDE_MS)
    }

    private fun onPlaybackChanged(playing: Boolean) {
        if (playing) {
            menuHandler.removeCallbacks(showMenuOnPauseRunnable)
            if (videoPlaying) return
            videoPlaying = true
            menuRevealedByTouch = false
            menuHandler.removeCallbacks(hideMenuRunnable)
            updateMenuButton()
        } else {
            // Небольшая задержка: переключение качества/источника не должно
            // заставлять иконку мигать на каждом buffer-событии.
            menuHandler.removeCallbacks(showMenuOnPauseRunnable)
            menuHandler.postDelayed(showMenuOnPauseRunnable, PLAYBACK_STOP_DELAY_MS)
        }
    }

    /* ---------- Продолжить просмотр (FR-4) ---------- */

    private fun updateResumeItem() {
        val entry = if (settings.resumeEnabled) resumeStore.latest() else null
        if (entry == null) {
            drawerResume.isVisible = false
            return
        }
        drawerResume.isVisible = true
        val title = entry.title.ifBlank { getString(R.string.app_name) }.take(48)
        drawerResume.text = getString(
            R.string.menu_resume,
            "$title · ${formatTime(entry.time)}",
        )
    }

    private fun showResumePrompt(entry: ResumeEntry) {
        if (!settings.resumeEnabled) return
        AlertDialog.Builder(this)
            .setTitle(R.string.resume_title)
            .setMessage(
                getString(
                    R.string.resume_message,
                    entry.title.ifBlank { getString(R.string.app_name) },
                    formatTime(entry.time),
                ),
            )
            .setPositiveButton(R.string.resume_continue) { _, _ -> startResume(entry) }
            .setNegativeButton(R.string.resume_later, null)
            .show()
    }

    private fun startResume(entry: ResumeEntry) {
        if (!settings.resumeEnabled) return
        pendingResume = entry
        webView.loadUrl(entry.url)
    }

    private fun applyPendingResume(url: String) {
        if (!settings.resumeEnabled) {
            pendingResume = null
            return
        }
        val entry = pendingResume ?: return
        if (!samePage(url, entry.url)) return
        pendingResume = null
        webView.evaluateJavascript(
            "window.__tvResume && window.__tvResume(${entry.toJson()}, ${settings.resumeRewindSeconds});",
            null,
        )
    }

    private fun samePage(first: String, second: String): Boolean {
        val a = Uri.parse(first)
        val b = Uri.parse(second)
        return a.host.equals(b.host, ignoreCase = true) &&
            a.path.orEmpty().trimEnd('/') == b.path.orEmpty().trimEnd('/')
    }

    private fun formatTime(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val secs = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, secs)
        }
    }

    private fun resetMenuForPage() {
        menuHandler.removeCallbacks(hideMenuRunnable)
        menuHandler.removeCallbacks(showMenuOnPauseRunnable)
        menuHandler.removeCallbacks(fullscreenSingleTapRunnable)
        lastFullscreenTapAt = 0
        pageFullscreen = false
        videoPlaying = false
        menuRevealedByTouch = false
        updateMenuButton()
    }

    /**
     * Двойной тап по видео. Если плеер уже в нативном fullscreen — выходим,
     * иначе отправляем странице нативную клавишу F (её понимает PlayerJS).
     */
    private fun toggleFullscreenFromPage() {
        if (configurator.isFullscreen) {
            configurator.exitFullscreen()
            return
        }
        if (pageFullscreen) {
            exitFullscreenInternal()
            return
        }
        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F))
        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F))
    }

    private fun updateMenuButton() {
        val hiddenByFullscreen = fullscreenUiHidden && isFullscreenActive()
        val baseVisible = drawerOpen || !hasTouchscreen || !videoPlaying || menuRevealedByTouch
        if (hasTouchscreen && videoPlaying && !menuRevealedByTouch && !hiddenByFullscreen) {
            // На тач-устройстве во время видео кнопка остаётся доступной,
            // но приглушена; касание делает её полностью видимой на 4 с.
            menuButton.isVisible = true
            menuButton.alpha = 0.55f
        } else {
            menuButton.isVisible = baseVisible && !hiddenByFullscreen
            menuButton.alpha = 1f
        }
        updateBackButton()
    }

    // Нативная кнопка возврата на предыдущую страницу (история WebView).
    // Видна на любой не стартовой странице; скрывается на стартовой, в меню,
    // fullscreen и на экране ошибки, чтобы не мешать соответствующим элементам.
    private fun updateBackButton() {
        if (!::backButton.isInitialized || !::webView.isInitialized) return
        val show = !isStartPage() && !drawerOpen && !isFullscreenActive() &&
            !(::errorView.isInitialized && errorView.isVisible)
        backButton.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun focusMenuButton() {
        // Показываем иконку, даже если она была скрыта во время видео:
        // так до меню можно добраться с пульта без кнопки «Настройки».
        menuRevealedByTouch = true
        updateMenuButton()
        menuButton.requestFocus()
    }

    private fun focusSearch() {
        // Ждём, пока закроется меню и WebView вернёт себе фокус: иначе
        // страница сбрасывает фокус на логотип и клавиатура тут же гаснет.
        webView.postDelayed({
            webView.evaluateJavascript(
                "(window.__tvFocusSearch && window.__tvFocusSearch()) || false",
            ) { result ->
                if (result?.contains("true") == true) {
                    webView.postDelayed({ showKeyboard() }, 120)
                }
            }
        }, 260)
    }

    private fun showSearchDialog() {
        val density = resources.displayMetrics.density
        val padding = (24 * density).toInt()
        val input = EditText(this).apply {
            setSingleLine()
            hint = getString(R.string.search_hint)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val container = FrameLayout(this).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.menu_search)
            .setView(container)
            .setPositiveButton(R.string.search_action) { _, _ -> submitSearch(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                submitSearch(input.text.toString())
                dialog.dismiss()
                true
            } else {
                false
            }
        }
        dialog.setOnShowListener {
            input.requestFocus()
            input.postDelayed({
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }, 150)
        }
        dialog.show()
    }

    private fun submitSearch(query: String) {
        val text = query.trim()
        if (text.isEmpty()) return
        webView.evaluateJavascript(
            "window.__tvSearch && window.__tvSearch(${JSONObject.quote(text)});",
            null,
        )
    }

    private fun handleBack() {
        // canGoBack() на некоторых WebView (эмулятор Android TV, Chrome 91)
        // возвращает false при непустой истории, поэтому смотрим индекс.
        val historyIndex = webView.copyBackForwardList().currentIndex
        when {
            isFullscreenActive() -> exitFullscreenInternal()
            // Нативный goBack() на некоторых WebView не срабатывает,
            // а history.back() в странице — срабатывает.
            historyIndex > 0 -> webView.evaluateJavascript("history.back()", null)
            !isStartPage() -> webView.loadUrl(rules.startUrl)
            else -> confirmExit()
        }
    }

    private fun contentOrigins(): Set<String> =
        rules.allowedHosts.map { "https://$it" }.toSet()

    private fun onPageError(code: Int, url: String) {
        val retryable = code == WebViewClient.ERROR_HOST_LOOKUP ||
            code == WebViewClient.ERROR_CONNECT ||
            code == WebViewClient.ERROR_TIMEOUT ||
            code <= -500
        if (retryable) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastMirrorSwitchElapsed > MIRROR_SWITCH_DEBOUNCE_MS) {
                val next = mirrorManager.autoSwitch(url, isLoggedIn(url))
                if (next != null) {
                    lastMirrorSwitchElapsed = now
                    pageHadError = false
                    hideError()
                    webView.loadUrl(next)
                    return
                }
            }
        }

        pageHadError = true
        errorView.visibility = View.VISIBLE
        updateBackButton()
        findViewById<TextView>(R.id.error_text).text = getString(R.string.error_load_failed)
        findViewById<Button>(R.id.error_retry).requestFocus()
    }

    private fun isLoggedIn(url: String): Boolean {
        val cookie = CookieManager.getInstance().getCookie(url) ?: return false
        return cookie.split(';').any { raw ->
            val part = raw.trim()
            if (!part.startsWith("dle_user_id=")) return@any false
            val value = part.substringAfter('=', "")
            value.isNotEmpty() && value != "0" && value != "-1"
        }
    }

    private fun showMirrorDialog(currentUrl: String?) {
        val origins = mirrorManager.candidates()
        if (origins.isEmpty()) return
        val currentHost = currentUrl?.let { Uri.parse(it).host }
        val labels = origins.map { origin ->
            val host = Uri.parse(origin).host.orEmpty()
            if (host.equals(currentHost, ignoreCase = true)) {
                getString(R.string.mirror_current, host)
            } else {
                host
            }
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.mirrors_title)
            .setItems(labels) { _, which ->
                val origin = origins[which]
                val host = Uri.parse(origin).host.orEmpty()
                if (host.equals(currentHost, ignoreCase = true)) return@setItems
                if (isLoggedIn(currentUrl ?: origin)) {
                    confirmMirrorSwitch(origin, currentUrl)
                } else {
                    loadMirror(origin, currentUrl)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmMirrorSwitch(origin: String, currentUrl: String?) {
        AlertDialog.Builder(this)
            .setTitle(R.string.mirror_switch_title)
            .setMessage(R.string.mirror_switch_warning)
            .setPositiveButton(R.string.mirror_switch) { _, _ -> loadMirror(origin, currentUrl) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun loadMirror(origin: String, currentUrl: String?) {
        mirrorManager.cancelStartup()
        hideError()
        val target = if (currentUrl != null && mirrorManager.isAllowed(currentUrl)) {
            mirrorManager.remap(currentUrl, origin)
        } else {
            mirrorManager.join(origin, "/")
        }
        webView.loadUrl(target)
    }

    private fun showAbout() {
        val host = Uri.parse(webView.url ?: rules.startUrl).host ?: rules.allowedHosts.first()
        val cachedAt = remoteRules.cachedAt()
        val rulesSource = if (cachedAt > 0) {
            val formatted = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                .format(Date(cachedAt))
            getString(R.string.about_rules_remote, formatted)
        } else {
            getString(R.string.about_rules_builtin)
        }
        val login = getString(
            if (isLoggedIn(webView.url ?: rules.startUrl)) {
                R.string.about_login_yes
            } else {
                R.string.about_login_no
            },
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.about_title)
            .setMessage(
                getString(
                    R.string.about_text,
                    BuildConfig.VERSION_NAME,
                    host,
                    rulesSource,
                    login,
                ),
            )
            .setPositiveButton(R.string.about_close, null)
            .show()
    }

    private fun updateDrawerLabels() {
        if (!::drawerMirror.isInitialized || !::webView.isInitialized) return
        val host = Uri.parse(webView.url ?: rules.startUrl).host
            ?: rules.allowedHosts.firstOrNull().orEmpty()
        drawerMirror.text = getString(R.string.menu_mirror, host)
        drawerPlayer.isVisible = isTitlePage()
        updateSettingsRows()
    }

    private fun isTitlePage(): Boolean {
        val path = Uri.parse(webView.url ?: return false).path ?: return false
        // Страница фильма/сериала, а не список каталога (/films/, жанры, /page/N/).
        return Regex("^/(films|series|cartoons|animation|documentaries)/(.*/)?\\d+-[^/]+\\.html$")
            .containsMatchIn(path)
    }

    /* ---------- Плеер: перевод, качество, громкость ---------- */

    // Видео ставится на паузу под нативными диалогами плеера и
    // возобновляется при закрытии последнего из них (вложенность меню).
    private fun pausePlaybackForDialog() {
        playerDialogDepth++
        webView.evaluateJavascript(
            "window.__tvPauseForDialog && window.__tvPauseForDialog()",
            null,
        )
    }

    private fun releasePlayerDialog() {
        playerDialogDepth = (playerDialogDepth - 1).coerceAtLeast(0)
        if (playerDialogDepth == 0) {
            webView.evaluateJavascript(
                "window.__tvResumeAfterDialog && window.__tvResumeAfterDialog()",
                null,
            )
        }
    }

    private fun trackPlayerDialog(dialog: AlertDialog) {
        dialog.setOnDismissListener { releasePlayerDialog() }
    }

    private fun showPlayerDialog() {
        if (!isTitlePage()) {
            Toast.makeText(this, R.string.player_no_video, Toast.LENGTH_SHORT).show()
            return
        }
        pausePlaybackForDialog()
        webView.evaluateJavascript(
            "(window.__tvPlayerInfo && window.__tvPlayerInfo()) || null",
        ) { result ->
            val info = runCatching { JSONObject(result) }.getOrNull()
            if (info == null) {
                releasePlayerDialog()
                Toast.makeText(this, R.string.player_no_video, Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            val translators = info.optJSONArray("translators") ?: JSONArray()
            var activeTranslator = "—"
            for (i in 0 until translators.length()) {
                val item = translators.optJSONObject(i) ?: continue
                if (item.optBoolean("active", false)) {
                    activeTranslator = item.optString("label")
                    break
                }
            }
            val quality = info.optString("quality").ifBlank { "—" }
            val volume = info.optInt("volume", 0)
            val position = info.optInt("position", 0)
            val duration = info.optInt("duration", 0)

            val labels = arrayOf(
                getString(
                    R.string.player_seek,
                    formatTime(position),
                    if (duration > 0) formatTime(duration) else "—",
                ),
                getString(R.string.player_translator, activeTranslator),
                getString(R.string.player_quality, quality),
                getString(R.string.player_volume, volume),
                getString(R.string.player_subtitles_title),
                getString(R.string.player_fullscreen),
            )
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.player_title)
                .setAdapter(tvAdapter(labels)) { _, which ->
                    when (which) {
                        0 -> showSeekDialog(position, duration)
                        1 -> showTranslatorDialog(translators)
                        2 -> showQualityDialog(quality)
                        3 -> showVolumeDialog(volume)
                        4 -> webView.evaluateJavascript(
                            "window.__tvPrepareSubtitles && window.__tvPrepareSubtitles();",
                            null,
                        )
                        5 -> toggleFullscreenFromPage()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            trackPlayerDialog(dialog)
            dialog.setOnShowListener {
                dialog.listView?.setSelection(0)
                dialog.listView?.requestFocus()
            }
            dialog.show()
        }
    }

    private fun openSeekDialog() {
        webView.evaluateJavascript(
            "(window.__tvPlayerInfo && window.__tvPlayerInfo()) || null",
        ) { result ->
            val info = runCatching { JSONObject(result) }.getOrNull() ?: return@evaluateJavascript
            showSeekDialog(
                info.optInt("position", 0),
                info.optInt("duration", 0),
            )
        }
    }

    private fun showSeekDialog(position: Int, duration: Int) {
        pausePlaybackForDialog()
        val total = duration.coerceAtLeast(1)
        val density = resources.displayMetrics.density
        val padding = (24 * density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
        }
        val label = TextView(this).apply {
            text = "${formatTime(position)} / ${formatTime(total)}"
        }
        val seekBar = SeekBar(this).apply {
            max = total
            progress = position.coerceIn(0, total)
            keyProgressIncrement = settings.seekStepSeconds.coerceAtLeast(5)
        }
        layout.addView(label)
        layout.addView(seekBar)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.player_seek_title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        trackPlayerDialog(dialog)
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                label.text = "${formatTime(progress)} / ${formatTime(total)}"
                if (fromUser) {
                    webView.evaluateJavascript(
                        "window.__tvSeekTo && window.__tvSeekTo($progress);",
                        null,
                    )
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        dialog.setOnShowListener { seekBar.requestFocus() }
        dialog.show()
    }

    private fun showTranslatorDialog(translators: JSONArray) {
        if (translators.length() == 0) {
            Toast.makeText(this, R.string.player_no_video, Toast.LENGTH_SHORT).show()
            return
        }
        pausePlaybackForDialog()
        val labels = ArrayList<String>()
        val ids = ArrayList<String>()
        for (i in 0 until translators.length()) {
            val item = translators.optJSONObject(i) ?: continue
            val label = item.optString("label")
            labels.add(if (item.optBoolean("active", false)) "• $label" else label)
            ids.add(item.optString("id"))
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.player_translator_title)
            .setAdapter(tvAdapter(labels.toTypedArray())) { _, which ->
                val id = ids.getOrNull(which) ?: return@setAdapter
                webView.evaluateJavascript(
                    "window.__tvSetTranslator && window.__tvSetTranslator(${JSONObject.quote(id)});",
                    null,
                )
                Toast.makeText(this, R.string.player_switch_translator, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        trackPlayerDialog(dialog)
        dialog.setOnShowListener {
            val active = ids.indices.firstOrNull { index ->
                translators.optJSONObject(index)?.optBoolean("active", false) == true
            } ?: 0
            dialog.listView?.setSelection(active)
            dialog.listView?.requestFocus()
        }
        dialog.show()
    }

    private fun showQualityDialog(currentQuality: String) {
        pausePlaybackForDialog()
        val qualities = arrayOf("4K", "2K", "1080p Ultra", "1080p", "720p", "480p", "360p")
        val labels = qualities.map {
            if (it.equals(currentQuality, ignoreCase = true)) "• $it" else it
        }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.player_quality_title)
            .setAdapter(tvAdapter(labels)) { _, which ->
                val quality = qualities[which]
                webView.evaluateJavascript(
                    "window.__tvSetQuality && window.__tvSetQuality(${JSONObject.quote(quality)});",
                    null,
                )
                Toast.makeText(this, R.string.player_switch_quality, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        trackPlayerDialog(dialog)
        dialog.setOnShowListener {
            val active = qualities.indexOfFirst {
                it.equals(currentQuality, ignoreCase = true)
            }.coerceAtLeast(0)
            dialog.listView?.setSelection(active)
            dialog.listView?.requestFocus()
        }
        dialog.show()
    }

    private fun showVolumeDialog(volume: Int) {
        pausePlaybackForDialog()
        val density = resources.displayMetrics.density
        val padding = (24 * density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
        }
        val label = TextView(this).apply {
            text = getString(R.string.player_volume, volume)
        }
        val seekBar = SeekBar(this).apply {
            max = 100
            progress = volume.coerceIn(0, 100)
        }
        layout.addView(label)
        layout.addView(seekBar)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.player_volume_title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                webView.evaluateJavascript(
                    "window.__tvSetVolume && window.__tvSetVolume(${seekBar.progress});",
                    null,
                )
            }
            .setNeutralButton(R.string.player_mute) { _, _ ->
                webView.evaluateJavascript(
                    "window.__tvSetVolume && window.__tvSetVolume(0);",
                    null,
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        trackPlayerDialog(dialog)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                label.text = getString(R.string.player_volume, progress)
                if (fromUser) {
                    webView.evaluateJavascript(
                        "window.__tvSetVolume && window.__tvSetVolume($progress);",
                        null,
                    )
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })

        dialog.setOnShowListener { seekBar.requestFocus() }
        dialog.show()
    }

    private fun showSubtitlesDialog() {
        webView.evaluateJavascript(
            "(window.__tvPlayerInfo && window.__tvPlayerInfo()) || null",
        ) { result ->
            val info = runCatching { JSONObject(result) }.getOrNull()
                ?: return@evaluateJavascript
            pausePlaybackForDialog()
            val tracks = info.optJSONArray("subtitles") ?: JSONArray()
            val labels = ArrayList<String>()
            val values = ArrayList<String>()
            var showingIndex = -1
            for (i in 0 until tracks.length()) {
                val track = tracks.optJSONObject(i) ?: continue
                val label = track.optString("label").ifBlank { continue }
                val showing = track.optBoolean("showing", false)
                if (showing) showingIndex = i
                values.add(label)
                val display = if (label == "откл.") {
                    getString(R.string.player_subtitles_off)
                } else {
                    label
                }
                labels.add(if (showing) "• $display" else display)
            }
            if (labels.isEmpty()) {
                labels.add(getString(R.string.player_subtitles_off))
                values.add("откл.")
            }
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.player_subtitles_title)
                .setAdapter(tvAdapter(labels.toTypedArray())) { _, which ->
                    val label = values.getOrNull(which) ?: return@setAdapter
                    webView.evaluateJavascript(
                        "window.__tvSetSubtitle && window.__tvSetSubtitle(${JSONObject.quote(label)});",
                        null,
                    )
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            trackPlayerDialog(dialog)
            dialog.setOnShowListener {
                dialog.listView?.setSelection(if (showingIndex >= 0) showingIndex else 0)
                dialog.listView?.requestFocus()
            }
            dialog.show()
        }
    }

    /* ---------- Обновления (FR-5) ---------- */

    private fun checkForUpdates(force: Boolean) {
        if (updateCheckInProgress || isFinishing || isDestroyed) return
        updateCheckInProgress = true
        if (force) Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show()

        updater.checkAsync(force) { result ->
            updateCheckInProgress = false
            if (isFinishing || isDestroyed) return@checkAsync
            when (result) {
                is UpdateResult.Available -> showUpdateDialog(result.info)
                UpdateResult.UpToDate -> if (force) {
                    Toast.makeText(this, R.string.update_latest, Toast.LENGTH_SHORT).show()
                }
                UpdateResult.Skipped -> Unit
                is UpdateResult.Error -> if (force) {
                    Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        if (updateDialog?.isShowing == true) return
        val sizeMb = String.format(Locale.US, "%.1f", info.size / (1024.0 * 1024.0))
        updateDialog = AlertDialog.Builder(this)
            .setTitle(R.string.update_available_title)
            .setMessage(getString(R.string.update_available_message, info.version, sizeMb))
            .setPositiveButton(R.string.update_now) { _, _ -> startUpdateDownload(info) }
            .setNegativeButton(R.string.update_later) { _, _ -> updater.skip(info.tag) }
            .setOnDismissListener { updateDialog = null }
            .show()
    }

    private fun startUpdateDownload(info: UpdateInfo) {
        if (progressDialog?.isShowing == true) return
        val density = resources.displayMetrics.density
        val padding = (24 * density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
        }
        val label = TextView(this).apply {
            text = getString(R.string.update_percent, 0)
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        layout.addView(label)
        layout.addView(bar)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.update_downloading)
            .setView(layout)
            .setCancelable(false)
            .show()
        progressDialog = dialog

        updater.downloadAsync(
            info,
            onProgress = { percent ->
                label.text = getString(R.string.update_percent, percent)
                bar.progress = percent
            },
        ) { result ->
            if (dialog.isShowing) dialog.dismiss()
            progressDialog = null
            result.onSuccess { file -> installUpdate(file) }
                .onFailure { error -> showUpdateError(error.message.orEmpty()) }
        }
    }

    private fun installUpdate(file: File) {
        if (!updater.canInstallPackages()) {
            pendingInstallFile = file
            AlertDialog.Builder(this)
                .setTitle(R.string.update_permission_title)
                .setMessage(R.string.update_permission_message)
                .setPositiveButton(R.string.update_permission_open) { _, _ ->
                    updater.openInstallSettings(this)
                }
                .setNegativeButton(R.string.update_later, null)
                .show()
            return
        }
        updater.install(this, file)
    }

    private fun showUpdateError(message: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.update_error_title)
            .setMessage(
                message.ifBlank { getString(R.string.update_check_failed) },
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun hideError() {
        errorView.visibility = View.GONE
        updateBackButton()
    }

    private fun isStartPage(): Boolean {
        val current = webView.url ?: return true
        val currentUri = Uri.parse(current)
        val host = currentUri.host ?: return false
        val path = currentUri.path
        if (!path.isNullOrEmpty() && path != "/") return false
        return rules.allowedHosts.any { it.equals(host, ignoreCase = true) }
    }

    private fun confirmExit() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressAt < EXIT_CONFIRM_TIMEOUT_MS) {
            finish()
        } else {
            lastBackPressAt = now
            Toast.makeText(this, R.string.exit_hint, Toast.LENGTH_SHORT).show()
        }
    }

    private fun tvAdapter(labels: Array<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent)
                (view as TextView).apply {
                    textSize = 20f
                    setPadding(48, 24, 48, 24)
                }
                return view
            }
        }

    private fun applyJsSettings() {
        webView.evaluateJavascript(
            "if(window.__tvApplySettings)window.__tvApplySettings(${jsSettings()});",
            null,
        )
    }

    private fun jsSettings(): String {
        val root = JSONObject()
            .put("seekStep", settings.seekStepSeconds)
            .put("subtitleScale", settings.subtitleScale)
            .put("cursorControl", settings.cursorControl)
            .put("titleFocus", rules.pages["title"]?.focus ?: DEFAULT_TITLE_FOCUS)

        rules.resume?.let { resume ->
            root.put(
                "resume",
                JSONObject()
                    .put("contentId", resume.contentIdSelector.orEmpty())
                    .put("translator", resume.translatorSelector.orEmpty())
                    .put("episode", resume.episodeSelector.orEmpty())
                    .put("video", resume.videoSelector.orEmpty())
                    .put("seasonAttr", resume.seasonAttribute.orEmpty())
                    .put("episodeAttr", resume.episodeAttribute.orEmpty())
                    .put("translatorAttr", resume.translatorAttribute.orEmpty()),
            )
        }
        return root.toString()
    }

    private fun showKeyboard() {
        // WebView уже во фокусе после закрытия меню; повторный requestFocus()
        // сбрасывал DOM-фокус на логотип и клавиатура сразу исчезала.
        getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private companion object {
        const val TV_KEYS_ASSET = "tvkeys.js"
        const val ABOUT_BLANK = "about:blank"
        const val DEFAULT_TITLE_FOCUS = "#player"
        const val EXIT_CONFIRM_TIMEOUT_MS = 2_000L
        const val DRAWER_ANIM_MS = 180L
        const val MENU_AUTO_HIDE_MS = 4_000L
        const val PLAYBACK_STOP_DELAY_MS = 1_200L
        const val DOUBLE_TAP_MS = 320L
        const val SINGLE_TAP_DELAY_MS = 280L
        const val TAP_SLOP_PX = 40f
        const val FULLSCREEN_CONTROLS_ZONE = 0.78f
        const val MIRROR_SWITCH_DEBOUNCE_MS = 1_500L
        const val UPDATE_CHECK_DELAY_MS = 5_000L
        const val SETTING_SEEK = 0
        const val SETTING_REWIND = 1
        const val SETTING_SUBTITLES = 2
        const val SETTING_MIRROR = 3
        const val SETTING_AUTOPLAY = 4
        const val SETTING_CURSOR = 5
        const val SETTING_RESUME = 6
        const val CURSOR_CLICK_DELAY_MS = 50L
        const val CURSOR_HOVER_INTERVAL_MS = 900L
        const val CURSOR_MOVE_WAKE_INTERVAL_MS = 800L
        const val CURSOR_SCROLL_INTERVAL_MS = 90L
        const val CURSOR_START_SPEED_DP_PER_SEC = 60f
        const val CURSOR_SPEED_DP_PER_SEC = 200f
        const val CURSOR_RAMP_SEC = 0.5f
        const val CURSOR_MAX_FRAME_STEP_DP = 4f
        const val CURSOR_MAX_FRAME_DT_SEC = 0.025f
        const val CURSOR_FIRST_FRAME_DT_SEC = 1f / 60f
        const val CURSOR_TAP_STEP_DP = 2f
        const val CURSOR_TIP_X_DP = 6f
        const val CURSOR_TIP_Y_DP = 3f
        const val FULLSCREEN_IDLE_TIMEOUT_MS = 3000L
        const val FULLSCREEN_WATCH_INTERVAL_MS = 250L
    }
}

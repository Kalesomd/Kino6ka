package io.github.kalesomd.hdrezka

import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.google.android.material.snackbar.Snackbar
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var rules: Rules
    private lateinit var bundledRules: Rules
    private lateinit var settings: SettingsStore
    private lateinit var libraryStore: LibraryStore
    private lateinit var legacyMigration: LegacyMigration
    private lateinit var posterCache: PosterCache
    private lateinit var cacheManager: CacheManager
    private lateinit var playbackTracker: PlaybackTracker
    private lateinit var remoteRules: RemoteRules
    private lateinit var mirrorManager: MirrorManager
    private lateinit var updater: Updater
    private lateinit var webView: WebView
    private lateinit var errorView: View
    private lateinit var emptyView: View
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
    private lateinit var drawerFavorites: TextView
    private lateinit var drawerHistory: TextView
    private lateinit var drawerMainPanel: View
    private lateinit var drawerSettingsPanel: View
    private lateinit var drawerSetSeek: TextView
    private lateinit var drawerSetResume: TextView
    private lateinit var drawerSetRewind: TextView
    private lateinit var drawerSetSubtitles: TextView
    private lateinit var drawerSetSubtitleBackground: TextView
    private lateinit var drawerSetSubtitleAutoApply: TextView
    private lateinit var drawerSetSubtitleLanguage: TextView
    private lateinit var drawerSetQuality: TextView
    private lateinit var drawerSetDensity: TextView
    private lateinit var drawerSetMirror: TextView
    private lateinit var drawerSetAutoplay: TextView
    private lateinit var drawerSetAutoNextEpisode: TextView
    private lateinit var drawerSetAutoNextSeason: TextView
    private lateinit var drawerSetCursor: TextView
    private lateinit var drawerSetStart: TextView
    private lateinit var drawerSetCache: TextView
    private lateinit var drawerSetBack: TextView
    private lateinit var starButton: ImageButton
    private lateinit var sleepTimerBadge: TextView
    private lateinit var libraryOverlay: View
    private lateinit var libraryBack: Button
    private lateinit var libraryTitle: TextView
    private lateinit var libraryAction: Button
    private lateinit var libraryFiltersScroll: HorizontalScrollView
    private lateinit var libraryFilters: LinearLayout
    private lateinit var libraryList: ListView
    private lateinit var libraryCachePanel: ScrollView
    private lateinit var libraryStatus: LinearLayout
    private lateinit var libraryStatusText: TextView
    private lateinit var libraryStatusButton: Button
    private lateinit var libraryLoading: ProgressBar
    private lateinit var cacheWebValue: TextView
    private lateinit var cachePostersValue: TextView
    private lateinit var cacheHistoryValue: TextView
    private lateinit var cacheFavoritesValue: TextView
    private lateinit var cacheClearHistory: Button
    private lateinit var cacheClearFavorites: Button
    private lateinit var cacheClearCache: Button
    private lateinit var libraryExecutor: ExecutorService
    private lateinit var posterExecutor: ExecutorService
    private var libraryAdapter: LibraryListAdapter? = null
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
    private var pendingResume: PendingResume? = null
    private var pendingStartOverPath: String? = null
    private var lastMirrorSwitchElapsed = 0L
    private var updateDialog: AlertDialog? = null
    private var progressDialog: AlertDialog? = null
    private var pendingInstallFile: File? = null
    private var updateCheckInProgress = false
    private var editableFocused = false
    private var playerDialogDepth = 0

    // Таймер сна и автопереход (FR-18/FR-19).
    private var sleepTimerTickScheduled = false
    private var lastSleepExpiredKey: String? = null
    private var lastSleepExpiredAt = 0L
    private var sleepStopPendingPath: String? = null
    private var currentPlaybackIdentityKey: String? = null
    private var handledEndedKey: String? = null
    private var endedProcessingKey: String? = null
    private var autoNextInFlight = false
    private var autoNextRequestSeq = 0L
    private var autoNextActiveRequestId = 0L
    private var autoNextActiveKey: String? = null
    private var autoNextTimeoutRunnable: Runnable? = null

    private data class PendingPlayerAction(
        val requestId: Long,
        val action: String,
        val pageToken: Long,
        val timeout: Runnable,
        val callback: (JSONObject) -> Unit,
    )

    private val pendingPlayerActions = HashMap<Long, PendingPlayerAction>()
    private var playerActionSeq = 0L
    private var preferenceRunSeq = 0L

    private val hasTouchscreen: Boolean by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    private val drawerItems = mutableListOf<View>()
    private val mainDrawerItems = mutableListOf<View>()
    private val settingsDrawerItems = mutableListOf<View>()
    private var drawerIndex = 0

    private val menuHandler = Handler(Looper.getMainLooper())
    private val sleepTimerTickRunnable = Runnable {
        sleepTimerTickScheduled = false
        onSleepTimerTick()
    }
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
    private var lastBackPressAt = 0L
    private var failedTargetUrl: String? = null
    private var lastErrorCode: Int = 0
    private var pageErrorKind: PageErrorKind? = null
    private var pageErrorHttpCode: Int? = null
    private var pageToken: Long = 0L
    private var searchDialog: Dialog? = null
    private var searchDialogToken = 0L
    private var searchDialogListGeneration = 0L
    private var searchDialogColdStart = false
    private var searchDialogSubmitted = false
    private var searchDialogInput: EditText? = null
    private var searchDialogScroll: ScrollView? = null
    private var searchDialogList: LinearLayout? = null
    private var searchDialogClear: Button? = null
    private var currentSearchHistory: List<SearchQueryRecord> = emptyList()
    private var mirrorDialog: Dialog? = null
    private var mirrorDialogToken = 0L
    private var mirrorProbeSession: MirrorProbeRunner.Session? = null
    private var mirrorDialogSpecs: List<ProbeRequestSpec> = emptyList()
    private var mirrorDialogResults: Array<MirrorProbeResult?> = emptyArray()
    private var mirrorDialogRows: List<MirrorDialogRow> = emptyList()
    private var mirrorDialogCheck: Button? = null
    private var mirrorDialogList: LinearLayout? = null
    private var mirrorDialogScroll: ScrollView? = null
    private var mirrorDialogActiveGeneration = 0L
    private var mirrorDialogChecking = false
    private var emptyStateKind: String? = null
    private var emptyStateUrl: String? = null
    private var densityClampNoticeShown = false
    private var currentPageUrl: String? = null
    private var currentCardMeta: CardMeta? = null
    private var cardMetaToken: Long = 0L
    private var starBusy = false
    private var starCurrentFavorite = false
    private var libraryReady = false
    private var libraryInitInProgress = false
    private var libraryInitError: String? = null
    private var startupDecisionDone = false
    private var resumePromptShown = false
    private var pendingSearchQuery: String? = null
    private var searchDeliveryAttempts = 0
    private var searchDeliveryActive = false
    private var deferredProgress: JSONObject? = null
    private var libraryDbErrorShown = false
    private var latestResumableEntry: HistoryRecord? = null
    private var libraryScreen: LibraryScreen = LibraryScreen.NONE
    private var libraryFromColdStart = false
    private var libraryPausedPlayback = false
    private var libraryFavoriteFilter: FavoriteFilterType = FavoriteFilterType.ALL
    private var libraryFavoriteCategoryId: Long? = null
    private var libraryReturnToState: LibraryReturnState? = null
    private var libraryOpenedCardPath: String? = null
    private var libraryOpenedCardUrl: String? = null
    private var favoritesLoaded = 0
    private var favoritesHasMore = false
    private var favoritesLoading = false
    private var favoritesRestorePos = 0
    private var favoritesRestoreTop = 0
    private var favoritesRestoreFocusKey: String? = null
    private var historyLoaded = 0
    private var historyHasMore = false
    private var historyLoading = false
    private var historyRestorePos = 0
    private var historyRestoreTop = 0
    private var historyRestoreFocusKey: String? = null
    private var cacheSnapshot: CacheSnapshot? = null
    private var libraryUiGeneration = 0L
    private var suppressedCurrentHistoryPath: String? = null
    private val suppressedHistoryKeys = mutableSetOf<String>()
    private var clearHistoryInFlight = false
    private var pendingListFocusIndex: Int? = null
    private var lastExplicitOpenPath: String? = null
    private var pendingResumeToken = 0L
    private var currentFavoritesList: List<FavoriteRecord> = emptyList()
    private var currentHistoryList: List<HistoryRecord> = emptyList()
    private val favoriteResumeByKey = HashMap<String, HistoryRecord>()
    private var pendingLibraryOpen: PendingLibraryOpen? = null
    private var libraryCategories: List<CategoryRecord> = emptyList()
    private var libraryFavoriteAllCount = 0
    private var libraryFavoriteUncategorizedCount = 0
    private var libraryPerfPending: LibraryScreen? = null
    private var libraryPerfStartedAt = 0L

    // Исходник tvkeys.js кэшируем, а __tvSettings собираем заново при каждой
    // инъекции: иначе шаг перемотки и прочие настройки застревают на значении
    // первого открытия (lazy-строка считалась один раз на Activity).
    private val tvKeysSource: String by lazy {
        assets.open(TV_KEYS_ASSET).bufferedReader().use { it.readText() }
    }

    private fun tvKeysJs(): String =
        "window.__tvSettings=${jsSettings()};window.__tvPageToken=$pageToken;window.__tvKeysSource=true;\n$tvKeysSource"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        libraryStore = LibraryStore(this)
        legacyMigration = LegacyMigration(this, libraryStore)
        posterCache = PosterCache.from(this)
        cacheManager = CacheManager(posterCache, libraryStore)
        libraryExecutor = Executors.newSingleThreadExecutor()
        posterExecutor = Executors.newFixedThreadPool(2)
        playbackTracker = PlaybackTracker(libraryStore)
        remoteRules = RemoteRules(this)
        bundledRules = Rules.load(this)
        rules = remoteRules.loadCached(bundledRules) ?: bundledRules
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
        emptyView = findViewById(R.id.empty_view)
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
        drawerFavorites = findViewById(R.id.drawer_favorites)
        drawerHistory = findViewById(R.id.drawer_history)
        starButton = findViewById(R.id.star_button)
        sleepTimerBadge = findViewById(R.id.sleep_timer_badge)
        setupLibraryUi()
        setupDrawer()
        updateResumeItem()
        updateLibraryMenuItems()

        keyMapper = TvKeyMapper(webView, settings, onShowKeyboard = { showKeyboard() },
            onUserPlay = { clearSleepStopPendingByUser() })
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
            onProgress = { progress -> onProgressMessage(progress) },
            onCardMeta = { meta -> onCardMetaMessage(meta) },
            onResumeStatus = { status -> onResumeStatusMessage(status) },
            onUserPlay = { msg -> onUserPlayMessage(msg) },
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
            onMainEnded = { json -> onMainEndedMessage(json) },
            onEpisodeTransition = { json -> onEpisodeTransitionMessage(json) },
            onPlayerAction = { json -> onPlayerActionMessage(json) },
            onDiagnostic = { json ->
                val kind = json.optString("kind", "").take(40)
                val reason = json.optString("reason", "").take(60)
                val path = json.optString("path", "").substringBefore('?').substringBefore('#').take(200)
                if (kind.isNotEmpty()) Log.i("MainActivity", "DOM diagnostic kind=$kind reason=$reason path=$path")
            },
        )
        webBridge.install()
        configurator.jsPromptHandler = { message, url -> webBridge.handlePrompt(message, url) }

        configurator.onPageStarted = { startedUrl ->
            if (BuildConfig.DEBUG) Log.d("MainActivity", "onPageStarted ${startedUrl.substringBefore('?').substringBefore('#')}")
            pageToken++
            currentPageUrl = startedUrl
            currentCardMeta = null
            cardMetaToken++
            starButton.visibility = View.GONE
            pageHadError = false
            pageErrorKind = null
            pageErrorHttpCode = null
            hideError()
            hideEmptyState()
            resetMenuForPage()
            cursorBlockScrollSeq++
            cursorBlockScrollPending = false
            cursorBlockLimitDir = 0
            if (!startedUrl.startsWith("about:")) {
                val openedPath = libraryOpenedCardPath
                if (openedPath != null &&
                    !UrlPolicy.sameRelativeCardPath(startedUrl, openedPath, rules.allowedHosts)
                ) {
                    libraryReturnToState = null
                    libraryOpenedCardPath = null
                    libraryOpenedCardUrl = null
                }
                val pending = pendingResume
                if (pending != null) {
                    if (!UrlPolicy.sameRelativeCardPath(startedUrl, pending.targetPath, rules.allowedHosts)) {
                        cancelPendingResume(callJs = true)
                    } else {
                        pending.evaluated = false
                    }
                }
                val startOver = pendingStartOverPath
                if (startOver != null &&
                    !UrlPolicy.sameRelativeCardPath(startedUrl, startOver, rules.allowedHosts)
                ) {
                    pendingStartOverPath = null
                }
                if (suppressedCurrentHistoryPath != null &&
                    !UrlPolicy.sameRelativeCardPath(startedUrl, suppressedCurrentHistoryPath, rules.allowedHosts)
                ) {
                    suppressedCurrentHistoryPath = null
                    suppressedHistoryKeys.clear()
                }
                onMainPageStarted(startedUrl)
            }
            if (!documentStartFilter) uiFilter.inject(webView)
        }
        configurator.onPageError = { error, url -> onWebError(error.errorCode, url) }
        configurator.onHttpError = { code, url -> onHttpStatusError(code, url) }
        configurator.onSslError = { url ->
            onPageErrorClassified(
                PageErrorKind.TLS,
                null,
                url.takeIf { it != ABOUT_BLANK && UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) },
                url,
            )
        }
        configurator.onPageFinished = { url ->
            currentPageUrl = url
            val success = !pageHadError && !url.startsWith("about:")
            if (!pageHadError) hideError()
            if (!documentStartFilter) uiFilter.inject(webView)
            if (!url.startsWith("about:")) {
                webView.evaluateJavascript(tvKeysJs(), null)
                applyJsSettings()
                webView.evaluateJavascript(
                    "window.__tvSendCardMeta && window.__tvSendCardMeta(true);",
                    null,
                )
                reconcileSleepTimerWithPage(url, clearMismatch = true, pageReady = true)
                if (success) {
                    applyPendingResume(url)
                    applyPendingStartOver(url)
                    deliverPendingSearch()
                    verifyPageAfterLoad(url, pageToken, 0)
                } else if (pageErrorKind == PageErrorKind.HTTP_404) {
                    val context = PageErrorClassifier.contextFor(url, rules.allowedHosts)
                    if (context == PageContext.CATALOG || context == PageContext.SEARCH) {
                        verifyNotFoundAsEmpty(url, pageToken)
                    }
                }
            }
            updateResumeItem()
            updateDrawerLabels()
            updateBackButton()
            if (!url.startsWith("about:") && isTitlePage()) {
                schedulePlaybackPreferencesForPage()
            }
        }
        configurator.configure()

        findViewById<Button>(R.id.error_retry).setOnClickListener {
            val target = failedTargetUrl?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }
                ?: webView.url?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }
                ?: mirrorManager.initialUrl()
            hideError()
            hideEmptyState()
            mirrorManager.cancelStartup()
            failedTargetUrl = target
            webView.loadUrl(target)
        }
        findViewById<Button>(R.id.error_back).setOnClickListener {
            hideError()
            hideEmptyState()
            handleBack()
        }
        findViewById<Button>(R.id.error_mirrors).setOnClickListener {
            val target = failedTargetUrl
                ?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }
                ?: currentPageUrl?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }
                ?: webView.url
            showMirrorDialog(target)
        }
        findViewById<Button>(R.id.empty_primary).setOnClickListener { handleEmptyPrimary() }
        findViewById<Button>(R.id.empty_back).setOnClickListener {
            hideEmptyState()
            handleBack()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (libraryScreen != LibraryScreen.NONE) {
                    handleLibraryBack()
                    return
                }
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

        remoteRules.fetchAsync(bundledRules)

        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) checkForUpdates(force = false)
        }, UPDATE_CHECK_DELAY_MS)

        initializeSleepTimerOnCreate()
        initializeLibraryAndStart(savedInstanceState)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // В открытом меню фокус ходит по пунктам детерминированно, даже если
        // под ним показан экран ошибки сети.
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
        if (libraryScreen != LibraryScreen.NONE) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_UP) &&
                (libraryScreen == LibraryScreen.HISTORY || libraryScreen == LibraryScreen.FAVORITES)
            ) {
                val focused = currentFocus
                val row = focused?.let { libraryList.getPositionForView(it) } ?: -1
                if (row >= 0) {
                    val next = row + if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                    if (next >= (libraryAdapter?.count ?: 0)) return true
                    if (next < 0) {
                        libraryBack.requestFocus()
                        return true
                    }
                    val focusId = focused?.id ?: R.id.library_item_main
                    libraryList.setSelection(next)
                    libraryList.post {
                        val child = libraryList.getChildAt(next - libraryList.firstVisiblePosition)
                        val target = child?.findViewById<View>(focusId)
                            ?.takeIf { it.visibility == View.VISIBLE && it.isEnabled }
                            ?: child?.findViewById(R.id.library_item_main)
                        target?.requestFocus()
                    }
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }
        if (errorView.isVisible) return super.dispatchKeyEvent(event)
        if (emptyView.isVisible) return super.dispatchKeyEvent(event)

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

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            event.keyCode in EXPLICIT_PLAY_KEYS
        ) {
            suppressedCurrentHistoryPath = null
            suppressedHistoryKeys.clear()
        }
        if (keyMapper.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (libraryScreen != LibraryScreen.NONE) return super.dispatchTouchEvent(ev)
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

    private fun isFullscreenActive(): Boolean =
        (::configurator.isInitialized && configurator.isFullscreen) || pageFullscreen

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
        if (::webView.isInitialized) reconcileSleepTimerOnResume()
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
        outState.putString(STATE_LIB_SCREEN, libraryScreen.name)
        if (libraryScreen != LibraryScreen.NONE) {
            outState.putString(STATE_LIB_FILTER, libraryFavoriteFilter.name)
            outState.putLong(
                STATE_LIB_CATEGORY,
                libraryFavoriteCategoryId ?: Long.MIN_VALUE,
            )
            outState.putBoolean(STATE_LIB_FROM_COLD, libraryFromColdStart)
            if (::libraryList.isInitialized && libraryScreen != LibraryScreen.CACHE) {
                outState.putInt(STATE_LIB_POS, libraryList.firstVisiblePosition)
                val child = libraryList.getChildAt(0)
                outState.putInt(STATE_LIB_TOP, child?.top ?: 0)
                outState.putString(STATE_LIB_FOCUS, focusedLibraryKey())
            }
        }
        libraryReturnToState?.let { state ->
            outState.putBoolean(STATE_RETURN_PRESENT, true)
            outState.putString(STATE_RETURN_SCREEN, state.screen.name)
            outState.putString(STATE_RETURN_FILTER, state.filter.name)
            outState.putLong(STATE_RETURN_CATEGORY, state.categoryId ?: Long.MIN_VALUE)
            outState.putInt(STATE_RETURN_POS, state.scrollPos)
            outState.putInt(STATE_RETURN_TOP, state.scrollTop)
            outState.putString(STATE_RETURN_FOCUS, state.focusKey)
            outState.putBoolean(STATE_RETURN_COLD, state.fromColdStart)
        }
        outState.putString(STATE_OPENED_CARD_PATH, libraryOpenedCardPath)
        val searchRoute = UrlPolicy.safeSearchRouteFromUrl(currentPageUrl ?: webView.url, rules.allowedHosts)
        if (searchRoute != null) outState.putString(STATE_SEARCH_ROUTE, searchRoute)
        failedTargetUrl?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }?.let {
            outState.putString(STATE_FAILED_TARGET, it)
        }
        pendingSearchQuery?.let { outState.putString(STATE_PENDING_SEARCH_QUERY, it) }
        val dialog = searchDialog
        if (dialog != null && dialog.isShowing && !searchDialogSubmitted) {
            outState.putBoolean(STATE_SEARCH_DIALOG_OPEN, true)
            outState.putString(STATE_SEARCH_DIALOG_QUERY, searchDialogInput?.text?.toString().orEmpty())
            outState.putBoolean(STATE_SEARCH_DIALOG_COLD, searchDialogColdStart)
        }
    }

    override fun onDestroy() {
        closeSearchDialog()
        closeMirrorDialog()
        menuHandler.removeCallbacks(sleepTimerTickRunnable)
        sleepTimerTickScheduled = false
        autoNextTimeoutRunnable?.let { menuHandler.removeCallbacks(it) }
        autoNextTimeoutRunnable = null
        menuHandler.removeCallbacksAndMessages(null)
        if (configurator.isFullscreen) configurator.exitFullscreen()
        libraryAdapter?.cancelPosters()
        preferenceRunSeq++
        discardPendingPlayerActions()
        runCatching { libraryExecutor.shutdownNow() }
        runCatching { libraryStore.close() }
        runCatching { posterExecutor.shutdownNow() }
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    /* ---------- Боковое меню (FR-10) ---------- */

    private fun setupDrawer() {
        val drawerTitle = findViewById<TextView>(R.id.drawer_title)
        val drawerVersionView = findViewById<TextView>(R.id.drawer_version)
        drawerVersionView.text =
            getString(R.string.menu_version, BuildConfig.VERSION_NAME)
        if (resources.configuration.screenHeightDp < 480) {
            // На сенсорном 800×454 (≈303 dp высоты) уменьшаем верхний отступ,
            // чтобы прокручиваемое меню и настройки оставляли больше места,
            // а заголовок не перекрывал кнопку закрытия.
            val density = resources.displayMetrics.density
            drawerPanel.setPadding(
                (8 * density).toInt(),
                (10 * density).toInt(),
                (8 * density).toInt(),
                (10 * density).toInt(),
            )
            drawerTitle.setPaddingRelative(
                (64 * density).toInt(),
                (4 * density).toInt(),
                (16 * density).toInt(),
                (2 * density).toInt(),
            )
            drawerVersionView.setPaddingRelative(
                (64 * density).toInt(),
                0,
                (16 * density).toInt(),
                (4 * density).toInt(),
            )
        }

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
        drawerSetSubtitleBackground = findViewById(R.id.drawer_set_subtitle_background)
        drawerSetSubtitleAutoApply = findViewById(R.id.drawer_set_subtitle_auto_apply)
        drawerSetSubtitleLanguage = findViewById(R.id.drawer_set_subtitle_language)
        drawerSetQuality = findViewById(R.id.drawer_set_quality)
        drawerSetDensity = findViewById(R.id.drawer_set_density)
        drawerSetMirror = findViewById(R.id.drawer_set_mirror)
        drawerSetAutoplay = findViewById(R.id.drawer_set_autoplay)
        drawerSetAutoNextEpisode = findViewById(R.id.drawer_set_auto_next_episode)
        drawerSetAutoNextSeason = findViewById(R.id.drawer_set_auto_next_season)
        drawerSetCursor = findViewById(R.id.drawer_set_cursor)
        drawerSetStart = findViewById(R.id.drawer_set_start)
        drawerSetCache = findViewById(R.id.drawer_set_cache)
        drawerSetBack = findViewById(R.id.drawer_set_back)

        mainDrawerItems.clear()
        mainDrawerItems.addAll(
            listOf(
                drawerResume, drawerFavorites, drawerHistory, search, home, settingsItem,
                mirrorItem, playerItem, refresh, back, about, updates, exit,
            ),
        )
        settingsDrawerItems.clear()
        settingsDrawerItems.addAll(
            listOf(
                drawerSetSeek, drawerSetResume, drawerSetRewind, drawerSetQuality,
                drawerSetSubtitles, drawerSetSubtitleBackground, drawerSetSubtitleAutoApply,
                drawerSetSubtitleLanguage, drawerSetDensity, drawerSetMirror, drawerSetAutoplay,
                drawerSetAutoNextEpisode, drawerSetAutoNextSeason, drawerSetCursor, drawerSetStart,
                drawerSetCache, drawerSetBack,
            ),
        )
        drawerItems.clear()
        drawerItems.addAll(mainDrawerItems)

        drawerResume.setOnClickListener {
            if (!settings.resumeEnabled) return@setOnClickListener
            val entry = latestResumableEntry ?: return@setOnClickListener
            closeDrawer()
            startResume(entry)
        }
        drawerFavorites.setOnClickListener {
            closeDrawer(restoreWebFocus = false)
            openLibraryScreen(LibraryScreen.FAVORITES, fromColdStart = false)
        }
        drawerHistory.setOnClickListener {
            if (!settings.resumeEnabled) return@setOnClickListener
            closeDrawer(restoreWebFocus = false)
            openLibraryScreen(LibraryScreen.HISTORY, fromColdStart = false)
        }
        search.setOnClickListener {
            closeDrawer()
            focusSearch()
        }
        home.setOnClickListener {
            closeDrawer()
            mirrorManager.cancelStartup()
            webView.loadUrl(currentOrigin() + "/")
        }
        settingsItem.setOnClickListener {
            showSettingsSection()
        }
        drawerSetSeek.setOnClickListener { cycleSetting(SETTING_SEEK) }
        drawerSetResume.setOnClickListener { cycleSetting(SETTING_RESUME) }
        drawerSetRewind.setOnClickListener { cycleSetting(SETTING_REWIND) }
        drawerSetSubtitles.setOnClickListener { cycleSetting(SETTING_SUBTITLES) }
        drawerSetSubtitleBackground.setOnClickListener { cycleSetting(SETTING_SUBTITLE_BACKGROUND) }
        drawerSetSubtitleAutoApply.setOnClickListener { cycleSetting(SETTING_SUBTITLE_AUTO_APPLY) }
        drawerSetSubtitleLanguage.setOnClickListener { showSubtitleLanguageDialog() }
        drawerSetQuality.setOnClickListener { showQualityPreferenceDialog() }
        drawerSetDensity.setOnClickListener { cycleSetting(SETTING_DENSITY) }
        drawerSetMirror.setOnClickListener { cycleSetting(SETTING_MIRROR) }
        drawerSetAutoplay.setOnClickListener { cycleSetting(SETTING_AUTOPLAY) }
        drawerSetAutoNextEpisode.setOnClickListener { cycleSetting(SETTING_AUTO_NEXT_EPISODE) }
        drawerSetAutoNextSeason.setOnClickListener { cycleSetting(SETTING_AUTO_NEXT_SEASON) }
        drawerSetCursor.setOnClickListener { cycleSetting(SETTING_CURSOR) }
        drawerSetStart.setOnClickListener { cycleSetting(SETTING_START) }
        drawerSetCache.setOnClickListener {
            closeDrawer(restoreWebFocus = false)
            openLibraryScreen(LibraryScreen.CACHE, fromColdStart = false)
        }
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
        drawerSetSubtitleBackground.text = getString(
            R.string.settings_subtitle_background,
            subtitleBackgroundLabel(settings.subtitleBackground),
        )
        drawerSetSubtitleAutoApply.text = getString(
            R.string.settings_subtitle_auto_apply,
            getString(if (settings.subtitleAutoApply) R.string.settings_state_on else R.string.settings_state_off),
        )
        drawerSetSubtitleLanguage.text = getString(
            R.string.settings_subtitle_language,
            subtitleLanguageLabel(settings.subtitleDefaultLanguage),
        )
        drawerSetQuality.text = getString(
            R.string.settings_quality_preference,
            qualityPreferenceLabel(settings.qualityPreference),
        )
        drawerSetDensity.text = densitySettingLabel()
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
        drawerSetAutoNextEpisode.text = getString(
            R.string.settings_auto_next_episode,
            getString(if (settings.autoNextEpisode) R.string.settings_on else R.string.settings_off),
        )
        drawerSetAutoNextSeason.text = getString(
            R.string.settings_auto_next_season,
            getString(if (settings.autoNextSeason) R.string.settings_on else R.string.settings_off),
        )
        drawerSetCursor.text = getString(
            R.string.settings_cursor,
            getString(if (settings.cursorControl) R.string.settings_on else R.string.settings_off),
        )
        drawerSetStart.text = getString(
            R.string.settings_start,
            getString(startDestinationLabel(settings.startDestination)),
        )
    }

    private fun currentWidthDp(): Int {
        val configWidth = resources.configuration.screenWidthDp
        if (configWidth > 0) return configWidth
        val metrics = resources.displayMetrics
        return if (metrics.density > 0f) (metrics.widthPixels / metrics.density).toInt() else metrics.widthPixels
    }

    private fun densityLabel(value: Int): String {
        val safe = CatalogDensity.sanitize(value)
        return if (safe == CatalogDensity.AS_SITE) {
            getString(R.string.settings_density_as_site)
        } else {
            getString(R.string.settings_density_count, safe)
        }
    }

    private fun densitySettingLabel(): String {
        val requested = CatalogDensity.sanitize(settings.catalogColumns)
        val effective = CatalogDensity.effectiveColumns(requested, currentWidthDp())
        return if (requested != CatalogDensity.AS_SITE && effective != requested) {
            getString(
                R.string.settings_density,
                getString(R.string.settings_density_clamped_label, densityLabel(requested), effective),
            )
        } else {
            getString(R.string.settings_density, densityLabel(requested))
        }
    }

    private fun startDestinationLabel(id: String): Int = when (StartDestination.sanitize(id)) {
        StartDestination.HOME -> R.string.start_home
        StartDestination.SEARCH -> R.string.start_search
        StartDestination.HISTORY -> R.string.start_history
        StartDestination.FAVORITES -> R.string.start_favorites
        StartDestination.LAST_PAGE -> R.string.start_last_page
        else -> R.string.start_legacy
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
            SETTING_SUBTITLE_BACKGROUND -> {
                val index = SubtitleStyleRules.BACKGROUNDS.indexOf(settings.subtitleBackground)
                    .coerceAtLeast(0)
                settings.subtitleBackground =
                    SubtitleStyleRules.BACKGROUNDS[(index + 1) % SubtitleStyleRules.BACKGROUNDS.size]
            }
            SETTING_SUBTITLE_AUTO_APPLY -> {
                settings.subtitleAutoApply = !settings.subtitleAutoApply
                if (settings.subtitleAutoApply) {
                    scheduleCurrentPagePreferences(includeTranslator = false, includeQuality = false, includeSubtitles = true)
                }
            }
            SETTING_DENSITY -> {
                val current = CatalogDensity.sanitize(settings.catalogColumns)
                val index = CatalogDensity.VALUES.indexOf(current).coerceAtLeast(0)
                val next = CatalogDensity.VALUES[(index + 1) % CatalogDensity.VALUES.size]
                settings.catalogColumns = next
                if (next != CatalogDensity.AS_SITE) {
                    val effective = CatalogDensity.effectiveColumns(next, currentWidthDp())
                    if (effective != next) {
                        Toast.makeText(
                            this,
                            getString(R.string.settings_density_clamped, effective, next),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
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
                if (!settings.resumeEnabled) {
                    cancelPendingResume(callJs = true)
                    val route = settings.lastRoute
                    if (route != null &&
                        UrlPolicy.canonicalTitlePath(route.substringBefore('?')) != null
                    ) {
                        settings.lastRoute = null
                    }
                }
                updateResumeItem()
                refreshLibraryUiIfOpen()
            }
            SETTING_AUTOPLAY -> settings.autoplayResume = !settings.autoplayResume
            SETTING_AUTO_NEXT_EPISODE -> settings.autoNextEpisode = !settings.autoNextEpisode
            SETTING_AUTO_NEXT_SEASON -> settings.autoNextSeason = !settings.autoNextSeason
            SETTING_CURSOR -> {
                settings.cursorControl = !settings.cursorControl
                updateCursorVisibility()
                if (settings.cursorControl) {
                    Toast.makeText(this, R.string.settings_cursor_hint, Toast.LENGTH_LONG).show()
                }
            }
            SETTING_START -> {
                val next = StartDestination.next(settings.startDestination)
                settings.startDestination = next
                if (next == StartDestination.LAST_PAGE) {
                    settings.lastRoute = if (!pageHadError && !errorView.isVisible) {
                        UrlPolicy.safeRouteFromUrl(
                            webView.url,
                            rules.allowedHosts,
                            settings.resumeEnabled,
                        )
                    } else {
                        null
                    }
                } else {
                    settings.lastRoute = null
                }
            }
        }
        applyJsSettings()
        updateSettingsRows()
        updateResumeItem()
        updateLibraryMenuItems()
    }

    /* ---------- Управление курсором ---------- */

    private fun cursorModeActive(): Boolean =
        settings.cursorControl && !drawerOpen && !editableFocused &&
            libraryScreen == LibraryScreen.NONE

    private fun updateCursorVisibility() {
        if (!::cursorView.isInitialized) return
        // Курсор лежит поверх fullscreen_container и остаётся активным в
        // полноэкранном видео; при бездействии в fullscreen скрывается вместе
        // с остальными элементами и возвращается при движении.
        val show = settings.cursorControl && !drawerOpen && !editableFocused &&
            libraryScreen == LibraryScreen.NONE &&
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
        updateStarButton()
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

    private fun closeDrawer(restoreWebFocus: Boolean = true) {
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
        if (restoreWebFocus && libraryScreen == LibraryScreen.NONE) webView.requestFocus()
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

    /* ---------- Инициализация библиотеки и стартовый выбор (FR-4, FR-12, FR-13) ---------- */

    private fun restoreReturnStateFromBundle(saved: Bundle) {
        if (!saved.getBoolean(STATE_RETURN_PRESENT, false)) return
        val screen = runCatching {
            LibraryScreen.valueOf(saved.getString(STATE_RETURN_SCREEN) ?: "")
        }.getOrNull() ?: return
        if (screen == LibraryScreen.NONE) return
        val filter = runCatching {
            FavoriteFilterType.valueOf(saved.getString(STATE_RETURN_FILTER) ?: "")
        }.getOrDefault(FavoriteFilterType.ALL)
        val category = saved.getLong(STATE_RETURN_CATEGORY, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }
        libraryReturnToState = LibraryReturnState(
            screen = screen,
            filter = filter,
            categoryId = category,
            scrollPos = saved.getInt(STATE_RETURN_POS, 0),
            scrollTop = saved.getInt(STATE_RETURN_TOP, 0),
            focusKey = saved.getString(STATE_RETURN_FOCUS),
            fromColdStart = saved.getBoolean(STATE_RETURN_COLD, false),
        )
        libraryOpenedCardPath = saved.getString(STATE_OPENED_CARD_PATH)
    }

    private fun initializeLibraryAndStart(saved: Bundle?) {
        if (libraryInitInProgress) return
        libraryInitInProgress = true
        val hosts = rules.allowedHosts
        libraryExecutor.execute {
            val result = runCatching {
                val migration = legacyMigration.migrate(hosts)
                if (migration is MigrationOutcome.Failed) {
                    throw IllegalStateException(migration.message)
                }
                val latest = libraryStore.latestResumable()
                Pair(migration, latest)
            }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                libraryInitInProgress = false
                val outcome = result.getOrNull()
                val failure = outcome == null
                if (failure) {
                    libraryInitError = result.exceptionOrNull()?.message ?: getString(R.string.library_error)
                    libraryReady = false
                    latestResumableEntry = null
                } else {
                    libraryInitError = null
                    libraryReady = true
                    latestResumableEntry = outcome?.second
                    libraryDbErrorShown = false
                }
                updateResumeItem()
                updateLibraryMenuItems()
                if (failure) {
                    val pending = pendingLibraryOpen
                    if (pending != null) {
                        pendingLibraryOpen = null
                        showLibraryStandaloneError(pending.screen, pending.fromColdStart, pending.restoreState)
                    } else {
                        proceedAfterLibraryInit(saved)
                    }
                } else {
                    val pending = pendingLibraryOpen
                    if (pending != null) {
                        pendingLibraryOpen = null
                        openLibraryScreen(pending.screen, pending.fromColdStart, pending.restoreState)
                    } else {
                        proceedAfterLibraryInit(saved)
                    }
                    processDeferredProgress()
                }
            }
        }
    }

    private fun proceedAfterLibraryInit(saved: Bundle?) {
        if (startupDecisionDone) return
        startupDecisionDone = true
        if (saved != null) {
            failedTargetUrl = saved.getString(STATE_FAILED_TARGET)?.takeIf {
                UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts)
            }
            pendingSearchQuery = saved.getString(STATE_PENDING_SEARCH_QUERY)?.let {
                SearchHistoryRules.normalize(it)
            }
            val restoredWeb = runCatching { webView.restoreState(saved) != null }.getOrDefault(false)
            restoreReturnStateFromBundle(saved)
            val screenName = saved.getString(STATE_LIB_SCREEN)
            val screen = runCatching { LibraryScreen.valueOf(screenName ?: "") }.getOrNull()
            if (screen != null && screen != LibraryScreen.NONE) {
                val filter = runCatching {
                    FavoriteFilterType.valueOf(saved.getString(STATE_LIB_FILTER) ?: "")
                }.getOrDefault(FavoriteFilterType.ALL)
                val categoryRaw = saved.getLong(STATE_LIB_CATEGORY, Long.MIN_VALUE)
                val restore = LibraryReturnState(
                    screen = screen,
                    filter = filter,
                    categoryId = categoryRaw.takeIf { it != Long.MIN_VALUE },
                    scrollPos = saved.getInt(STATE_LIB_POS, 0),
                    scrollTop = saved.getInt(STATE_LIB_TOP, 0),
                    focusKey = saved.getString(STATE_LIB_FOCUS),
                    fromColdStart = saved.getBoolean(STATE_LIB_FROM_COLD, false),
                )
                openLibraryScreen(screen, restore.fromColdStart, restore)
                return
            }
            val searchDialogOpen = saved.getBoolean(STATE_SEARCH_DIALOG_OPEN, false)
            if (!restoredWeb) {
                val savedSearchRoute = saved.getString(STATE_SEARCH_ROUTE)
                val searchUrl = savedSearchRoute?.takeIf { it.isNotBlank() }?.let {
                    UrlPolicy.resolveSearchRelative(currentOrigin(), it, rules.allowedHosts)
                }
                if (searchUrl != null) {
                    mirrorManager.cancelStartup()
                    failedTargetUrl = failedTargetUrl ?: searchUrl
                    webView.loadUrl(searchUrl)
                } else if (!searchDialogOpen) {
                    // Один безопасный запасной переход при неудачном восстановлении.
                    loadHomeColdStart()
                }
            }
            if (searchDialogOpen) {
                val query = saved.getString(STATE_SEARCH_DIALOG_QUERY).orEmpty()
                val cold = saved.getBoolean(STATE_SEARCH_DIALOG_COLD, false)
                showSearchDialog(coldStart = cold, initialQuery = query)
            }
            return
        }
        performColdStart()
    }

    private fun performColdStart() {
        val startSetting = StartDestination.sanitize(settings.startDestination)
        val resumeEnabled = settings.resumeEnabled
        val resumable = if (resumeEnabled) latestResumableEntry else null
        val validLast = resolveLastRoute()
        val action = LaunchPolicy.decide(
            savedStateRestorable = false,
            context = LaunchContext(
                startSetting = startSetting,
                resumeEnabled = resumeEnabled,
                autoplayResume = settings.autoplayResume,
                hasResumableResume = resumable != null,
                hasValidLastRoute = validLast != null,
            ),
        )
        when (action) {
            LaunchAction.RESUME -> {
                val entry = resumable
                if (entry != null) startResume(entry) else loadHomeColdStart()
            }
            LaunchAction.HOME_WITH_PROMPT -> {
                loadHomeColdStart()
                val entry = resumable
                if (entry != null && !resumePromptShown) {
                    resumePromptShown = true
                    showResumePrompt(entry)
                }
            }
            LaunchAction.HOME -> loadHomeColdStart()
            LaunchAction.SEARCH -> {
                showSearchDialog(coldStart = true)
            }
            LaunchAction.HISTORY -> {
                if (resumeEnabled) {
                    openLibraryScreen(LibraryScreen.HISTORY, fromColdStart = true)
                } else {
                    loadHomeColdStart()
                }
            }
            LaunchAction.FAVORITES -> openLibraryScreen(LibraryScreen.FAVORITES, fromColdStart = true)
            LaunchAction.LAST_ROUTE -> {
                val route = validLast
                if (route != null) {
                    mirrorManager.beginStartup()
                    mirrorManager.rememberAttempt(route)
                    webView.loadUrl(route)
                } else {
                    loadHomeColdStart()
                }
            }
            LaunchAction.RESTORE_STATE -> Unit
        }
    }

    private fun loadHomeColdStart() {
        mirrorManager.beginStartup()
        webView.loadUrl(mirrorManager.initialUrl())
    }

    private fun currentOrigin(): String {
        val hosts = UrlPolicy.normalizeAllowedHosts(rules.allowedHosts)
        val current = runCatching { Uri.parse(webView.url ?: "") }.getOrNull()
        val currentHost = current?.host?.lowercase(Locale.ROOT)
        if (current?.scheme == "https" && currentHost != null && currentHost in hosts) {
            return "https://$currentHost"
        }
        val last = runCatching { Uri.parse(settings.lastMirror ?: "") }.getOrNull()
        val lastHost = last?.host?.lowercase(Locale.ROOT)
        if (last?.scheme == "https" && lastHost != null && lastHost in hosts) {
            return "https://$lastHost"
        }
        val start = Uri.parse(rules.startUrl)
        return "https://${start.host}"
    }

    private fun resolveLastRoute(): String? {
        if (settings.startDestination != StartDestination.LAST_PAGE) return null
        val route = settings.lastRoute ?: return null
        val origin = currentOrigin()
        val resolved = UrlPolicy.resolveRelative(origin, route, rules.allowedHosts) ?: return null
        val safe = UrlPolicy.safeRouteFromUrl(resolved, rules.allowedHosts, settings.resumeEnabled)
            ?: return null
        return resolved.takeIf {
            val normalized = safe.trimEnd('/').ifEmpty { "/" }
            val resolvedPath = (runCatching { Uri.parse(resolved).path }.getOrNull()
                ?.trimEnd('/')?.ifEmpty { "/" } ?: "/")
            normalized == resolvedPath || safe.contains("?")
        }
    }

    private fun maybeSaveLastRoute(url: String?, force: Boolean = false) {
        if (settings.startDestination != StartDestination.LAST_PAGE) return
        if (!force && pageHadError) return
        if (force && (pageHadError || errorView.isVisible)) return
        val safe = UrlPolicy.safeRouteFromUrl(url, rules.allowedHosts, settings.resumeEnabled) ?: return
        settings.lastRoute = safe
    }

    private fun updateResumeItem() {
        val entry = if (settings.resumeEnabled) latestResumableEntry else null
        if (entry == null) {
            drawerResume.isVisible = false
        } else {
            drawerResume.isVisible = true
            val title = shortTitle(
                entry.title.ifBlank { getString(R.string.library_unknown_title) },
                36,
            )
            drawerResume.text = getString(
                R.string.menu_resume,
                "$title · ${formatTime(entry.timeSec)}",
            )
        }
        updateLibraryMenuItems()
    }

    private fun updateLibraryMenuItems() {
        if (!::drawerHistory.isInitialized) return
        drawerHistory.isVisible = settings.resumeEnabled
        if (::starButton.isInitialized) updateStarButton()
        if (drawerOpen && libraryScreen == LibraryScreen.NONE) {
            val focused = drawerItems.getOrNull(drawerIndex)
            if (focused != null && !focused.isVisible) {
                val next = drawerItems.indexOfFirst { it.isVisible }.coerceAtLeast(0)
                drawerIndex = next
                if (drawerOpen) drawerItems.getOrNull(next)?.requestFocus()
            }
        }
    }

    private fun refreshLatestResumable() {
        if (!libraryReady) return
        runLibraryIoResult(
            work = { libraryStore.latestResumable() },
            onSuccess = { latest ->
                latestResumableEntry = latest
                updateResumeItem()
            },
        )
    }

    private fun runLibraryIo(
        work: () -> Unit,
        onSuccess: () -> Unit = {},
        onError: ((String) -> Unit)? = null,
    ) {
        if (!libraryReady) {
            onError?.invoke(libraryInitError ?: getString(R.string.library_error))
            return
        }
        libraryExecutor.execute {
            val result = runCatching { work() }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                result.onSuccess { onSuccess() }.onFailure { error ->
                    val message = error.message ?: getString(R.string.library_error)
                    onError?.invoke(message)
                }
            }
        }
    }

    private fun <T> runLibraryIoResult(
        work: () -> T,
        onSuccess: (T) -> Unit,
        onError: ((String) -> Unit)? = null,
    ) {
        if (!libraryReady) {
            onError?.invoke(libraryInitError ?: getString(R.string.library_error))
            return
        }
        libraryExecutor.execute {
            val result = runCatching { work() }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                result.onSuccess(onSuccess).onFailure { error ->
                    val message = error.message ?: getString(R.string.library_error)
                    if (!libraryDbErrorShown) {
                        libraryDbErrorShown = true
                        Toast.makeText(this, getString(R.string.library_db_error, message), Toast.LENGTH_LONG).show()
                    }
                    onError?.invoke(message)
                }
            }
        }
    }

    private fun formatLibraryError(error: String?): String =
        error?.takeIf { it.isNotBlank() } ?: getString(R.string.library_error)

    /* ---------- Продолжить просмотр (FR-4, FR-12) ---------- */

    private fun showResumePrompt(entry: HistoryRecord) {
        if (!settings.resumeEnabled) return
        AlertDialog.Builder(this)
            .setTitle(R.string.resume_title)
            .setMessage(
                getString(
                    R.string.resume_message,
                    shortTitle(entry.title.ifBlank { getString(R.string.library_unknown_title) }, 64),
                    formatTime(entry.timeSec),
                ),
            )
            .setPositiveButton(R.string.resume_continue) { _, _ -> startResume(entry) }
            .setNegativeButton(R.string.resume_later, null)
            .show()
    }

    private fun startResume(entry: HistoryRecord, startOver: Boolean = false) {
        if (!startOver && !settings.resumeEnabled) return
        if (libraryScreen != LibraryScreen.NONE) closeLibraryOverlay(restorePlayback = false)
        val url = UrlPolicy.resolveRelative(currentOrigin(), entry.path, rules.allowedHosts) ?: run {
            Toast.makeText(this, R.string.library_card_open_failed, Toast.LENGTH_LONG).show()
            return
        }
        mirrorManager.cancelStartup()
        clearHistorySuppressionForPath(entry.path)
        if (startOver) {
            cancelPendingResume(callJs = true)
            // Старый документ больше не должен успеть записать прежнюю позицию,
            // пока сброс записи и переход на карточку выполняются асинхронно.
            pageToken++
            pendingStartOverPath = entry.path
            lastExplicitOpenPath = entry.path
            runLibraryIo(
                work = { libraryStore.resetHistoryEntry(entry.id) },
                onSuccess = {
                    refreshLatestResumable()
                    webView.loadUrl(url)
                },
                onError = { message ->
                    pendingStartOverPath = null
                    webView.evaluateJavascript("window.__tvPageToken=$pageToken;", null)
                    Toast.makeText(
                        this,
                        getString(R.string.library_db_error, formatLibraryError(message)),
                        Toast.LENGTH_LONG,
                    ).show()
                },
            )
        } else {
            pendingStartOverPath = null
            lastExplicitOpenPath = entry.path
            pendingResume = PendingResume(
                entry = entry,
                targetPath = entry.path,
                url = url,
                token = ++pendingResumeToken,
            )
            webView.loadUrl(url)
        }
    }

    private fun cancelPendingResume(callJs: Boolean) {
        if (pendingResume == null && !callJs) return
        pendingResume = null
        pendingResumeToken++
        if (callJs && ::webView.isInitialized) {
            webView.evaluateJavascript(
                "window.__tvCancelResume && window.__tvCancelResume();",
                null,
            )
        }
    }

    private fun applyPendingResume(url: String) {
        if (!settings.resumeEnabled) {
            cancelPendingResume(callJs = true)
            return
        }
        val pending = pendingResume ?: return
        if (pageHadError || url.startsWith("about:")) return
        if (!UrlPolicy.sameRelativeCardPath(url, pending.targetPath, rules.allowedHosts)) return
        if (pending.evaluated) return
        if (pending.attempts >= RESUME_MAX_ATTEMPTS) {
            pendingResume = null
            Toast.makeText(this, R.string.library_continue_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        pending.attempts++
        pending.evaluated = true
        val resolved = UrlPolicy.resolveRelative(currentOrigin(), pending.entry.path, rules.allowedHosts)
            ?: pending.url
        val entryJson = pending.entry.toResumeJson(resolved)
        val js = "(function(){try{return !!(window.__tvResume && window.__tvResume($entryJson, ${settings.resumeRewindSeconds}));}catch(e){return false;}})()"
        webView.evaluateJavascript(js) { result ->
            if (pendingResume !== pending) return@evaluateJavascript
            if (result?.contains("true") == true) return@evaluateJavascript
            if (pending.attempts >= RESUME_MAX_ATTEMPTS) {
                pendingResume = null
                Toast.makeText(this, R.string.library_continue_unavailable, Toast.LENGTH_LONG).show()
                return@evaluateJavascript
            }
            pending.evaluated = false
            menuHandler.postDelayed({
                if (pendingResume === pending) applyPendingResume(currentPageUrl ?: url)
            }, 1200)
        }
    }

    private fun applyPendingStartOver(url: String) {
        val target = pendingStartOverPath ?: return
        if (pageHadError || url.startsWith("about:")) return
        if (!UrlPolicy.sameRelativeCardPath(url, target, rules.allowedHosts)) return
        pendingStartOverPath = null
        webView.evaluateJavascript(
            "window.__tvStartOver && window.__tvStartOver();",
            null,
        )
        schedulePlaybackPreferencesForPage(600L)
    }

    private fun onResumeStatusMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        val pending = pendingResume ?: return
        val rawUrl = json.optString("url", "")
        if (!UrlPolicy.sameRelativeCardPath(rawUrl, pending.targetPath, rules.allowedHosts)) return
        if (json.optBoolean("ok", false)) {
            pendingResume = null
            schedulePlaybackPreferencesForPage(350L)
            return
        }
        val reason = json.optString("reason", "")
        pendingResume = null
        val message = when (reason) {
            "missing_translator", "translator_failed", "missing_episode", "episode_failed",
            "timeout", "video_lost", "failed",
            -> getString(R.string.library_continue_unavailable)
            else -> getString(R.string.library_continue_unavailable)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        schedulePlaybackPreferencesForPage(350L)
    }

    private fun onUserPlayMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        val rawUrl = json.optString("url", "")
        val path = runCatching {
            UrlPolicy.parseAllowedUrl(rawUrl, rules.allowedHosts)?.path?.let { UrlPolicy.canonicalTitlePath(it) }
        }.getOrNull() ?: return
        if (suppressedCurrentHistoryPath == path) {
            suppressedCurrentHistoryPath = null
        }
        suppressedHistoryKeys.clear()
        sleepStopPendingPath = null
        lastSleepExpiredKey = null
        lastSleepExpiredAt = 0L
        if (!autoNextInFlight) {
            handledEndedKey = null
            endedProcessingKey = null
        }
    }

    /* ---------- Карточка, звезда избранного (FR-11) ---------- */

    private fun parseCardMeta(json: JSONObject): CardMeta? {
        val rawUrl = json.optString("url", "")
        val parsed = UrlPolicy.parseAllowedUrl(rawUrl, rules.allowedHosts) ?: return null
        val path = UrlPolicy.canonicalTitlePath(parsed.path) ?: return null
        val pathKind = UrlPolicy.kindFromPath(path) ?: return null
        val rawKind = json.optString("kind", "").trim().lowercase(Locale.ROOT)
        if (rawKind.isNotEmpty() && rawKind != pathKind) return null
        val kind = pathKind
        val title = TitlePolicy.sanitize(json.optString("title", ""))
        if (title.isEmpty() || TitlePolicy.isUnsafe(title)) return null
        val contentId = json.optString("content_id", "").trim().takeIf { UrlPolicy.isValidContentId(it) }
        val year = if (json.has("year") && !json.isNull("year")) {
            json.optInt("year", 0).takeIf { it in 1800..2200 }
        } else null
        val poster = UrlPolicy.validatePosterUrl(json.optString("poster", ""))
        return CardMeta(kind = kind, path = path, contentId = contentId, title = title, year = year, posterUrl = poster)
    }

    private fun onCardMetaMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        if (pageHadError || errorView.isVisible) return
        val meta = parseCardMeta(json) ?: return
        val currentPath = currentPageUrl?.let {
            UrlPolicy.parseAllowedUrl(it, rules.allowedHosts)?.path?.let { p -> UrlPolicy.canonicalTitlePath(p) }
        } ?: return
        if (meta.path != currentPath) return
        updatePlaybackIdentity(json, currentPath)
        val changed = meta != currentCardMeta
        currentCardMeta = meta
        if (!changed && ::starButton.isInitialized) return
        val token = ++cardMetaToken
        starCurrentFavorite = false
        updateStarButton()
        if (!libraryReady) return
        runLibraryIoResult(
            work = { libraryStore.isFavoriteForMeta(meta) },
            onSuccess = { fav ->
                if (token == cardMetaToken && currentCardMeta == meta) {
                    starCurrentFavorite = fav
                    updateStarButton()
                }
            },
            onError = { /* звезда остаётся доступной для повтора нажатием */ },
        )
    }

    private fun updateStarButton() {
        if (!::starButton.isInitialized || !::webView.isInitialized) return
        val meta = currentCardMeta
        val show = libraryScreen == LibraryScreen.NONE &&
            !isFullscreenActive() &&
            !pageHadError &&
            !(::errorView.isInitialized && errorView.isVisible) &&
            meta != null &&
            meta.title.isNotBlank() &&
            !TitlePolicy.isUnsafe(meta.title) &&
            currentPageUrl?.let { UrlPolicy.sameRelativeCardPath(it, meta.path, rules.allowedHosts) } == true
        if (!show) {
            starButton.visibility = View.GONE
            return
        }
        starButton.visibility = View.VISIBLE
        starButton.isEnabled = !starBusy
        starButton.alpha = if (starBusy) 0.5f else 1f
        starButton.setImageResource(
            if (starCurrentFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
        )
        starButton.contentDescription = getString(
            if (starCurrentFavorite) R.string.library_remove_favorite else R.string.library_add_favorite,
        )
    }

    private fun onStarClicked() {
        if (starBusy || !libraryReady) return
        val meta = currentCardMeta ?: return
        if (pageHadError || errorView.isVisible || isFullscreenActive()) return
        if (currentPageUrl?.let { UrlPolicy.sameRelativeCardPath(it, meta.path, rules.allowedHosts) } != true) return
        starBusy = true
        updateStarButton()
        runLibraryIoResult(
            work = { libraryStore.toggleFavorite(meta) },
            onSuccess = { result ->
                starBusy = false
                if (result == null) {
                    updateStarButton()
                    return@runLibraryIoResult
                }
                starCurrentFavorite = result.added
                updateStarButton()
                if (result.added) {
                    Toast.makeText(this, R.string.library_added_favorite, Toast.LENGTH_SHORT).show()
                } else {
                    val removal = result.removed
                    showUndoSnackbar(R.string.library_removed_favorite) {
                        if (removal != null) undoFavoriteRemoval(removal, meta)
                    }
                }
                if (libraryScreen == LibraryScreen.FAVORITES) refreshLibraryUiIfOpen()
            },
            onError = {
                starBusy = false
                updateStarButton()
                Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
            },
        )
    }

    private fun undoFavoriteRemoval(removal: FavoriteRemoval, meta: CardMeta) {
        runLibraryIoResult(
            work = { libraryStore.restoreFavorite(removal) },
            onSuccess = {
                if (currentCardMeta == meta) {
                    starCurrentFavorite = true
                    updateStarButton()
                }
                if (libraryScreen == LibraryScreen.FAVORITES) refreshLibraryUiIfOpen()
            },
            onError = { Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show() },
        )
    }

    private fun showUndoSnackbar(messageRes: Int, onUndo: () -> Unit) {
        val snackbar = Snackbar.make(findViewById(R.id.root), messageRes, Snackbar.LENGTH_LONG)
            .setAction(R.string.library_undo) { onUndo() }
        snackbar.show()
        val view = snackbar.view
        // Корень Snackbar делаем неfocused, чтобы с пульта фокус попадал
        // сразу на кнопку «Отменить», а не на панель без действия.
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        (view as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        view.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.let { action ->
            action.isFocusable = true
            action.isFocusableInTouchMode = false
        }
    }

    private fun removeFavoriteWithUndo(cardKey: String) {
        val indexBefore = currentFavoritesList.indexOfFirst { it.card.key == cardKey }
        if (libraryScreen == LibraryScreen.FAVORITES) {
            pendingListFocusIndex = indexBefore.takeIf { it >= 0 }
        }
        runLibraryIoResult(
            work = { libraryStore.removeFavorite(cardKey) },
            onSuccess = { removal ->
                if (removal == null) {
                    if (libraryScreen == LibraryScreen.FAVORITES) pendingListFocusIndex = null
                    return@runLibraryIoResult
                }
                if (currentCardMeta != null) {
                    runLibraryIoResult(
                        work = { libraryStore.isFavoriteForMeta(currentCardMeta!!) },
                        onSuccess = { fav -> starCurrentFavorite = fav; updateStarButton() },
                    )
                }
                refreshFavoritesData(reset = true)
                refreshLatestResumable()
                showUndoSnackbar(R.string.favorites_deleted) {
                    if (libraryScreen == LibraryScreen.FAVORITES) {
                        pendingListFocusIndex = indexBefore.takeIf { it >= 0 }
                    }
                    runLibraryIoResult(
                        work = { libraryStore.restoreFavorite(removal) },
                        onSuccess = {
                            refreshFavoritesData(reset = true)
                            if (currentCardMeta != null) {
                                runLibraryIoResult(
                                    work = { libraryStore.isFavoriteForMeta(currentCardMeta!!) },
                                    onSuccess = { fav -> starCurrentFavorite = fav; updateStarButton() },
                                )
                            }
                        },
                        onError = { Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show() },
                    )
                }
            },
            onError = {
                if (libraryScreen == LibraryScreen.FAVORITES) pendingListFocusIndex = null
                Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
            },
        )
    }

    /* ---------- Прогресс, подавление возврата удалённых записей ---------- */

    private fun isValidPageMessage(json: JSONObject): Boolean {
        val token = json.optLong("pageToken", -1L)
        if (token >= 0 && token != pageToken) return false
        return true
    }

    private fun onProgressMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        if (pageHadError || errorView.isVisible) return
        updatePlaybackIdentity(json)
        if (!settings.resumeEnabled) return
        if (clearHistoryInFlight) return
        val rawUrl = json.optString("url", "")
        val parsed = UrlPolicy.parseAllowedUrl(rawUrl, rules.allowedHosts) ?: return
        val path = UrlPolicy.canonicalTitlePath(parsed.path) ?: return
        val currentPath = currentPageUrl?.let {
            UrlPolicy.parseAllowedUrl(it, rules.allowedHosts)?.path?.let { p -> UrlPolicy.canonicalTitlePath(p) }
        } ?: return
        if (path != currentPath) return
        if (suppressedCurrentHistoryPath == path) return
        val season = HistoryRules.seasonKey(json.optString("season", ""))
        val episode = HistoryRules.episodeKey(json.optString("episode", ""))
        val meta = currentCardMeta
        val cardKey = meta?.takeIf { it.path == path }?.cardKey
        if (cardKey != null && suppressedHistoryKeys.contains("$cardKey|$season|$episode")) return
        if (!libraryReady) {
            deferredProgress = json
            return
        }
        val metaSnapshot = meta
        val hosts = rules.allowedHosts
        val pageTokenSnapshot = pageToken
        libraryExecutor.execute {
            val saved = runCatching {
                playbackTracker.onProgress(json, hosts, metaSnapshot, System.currentTimeMillis())
            }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                saved.onFailure {
                    if (!libraryDbErrorShown) {
                        libraryDbErrorShown = true
                        Toast.makeText(
                            this,
                            getString(R.string.library_db_error, it.message ?: ""),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                if (saved.getOrNull() != null && pageTokenSnapshot == pageToken) {
                    refreshLatestResumable()
                    updateResumeItem()
                }
            }
        }
    }

    private fun processDeferredProgress() {
        val json = deferredProgress
        deferredProgress = null
        if (json != null && libraryReady) onProgressMessage(json)
    }

    private fun clearHistorySuppressionForPath(path: String?) {
        if (path == null) {
            suppressedCurrentHistoryPath = null
            suppressedHistoryKeys.clear()
            return
        }
        val canonical = UrlPolicy.canonicalTitlePath(path)
        if (canonical != null && suppressedCurrentHistoryPath == canonical) {
            suppressedCurrentHistoryPath = null
        }
        if (canonical != null) {
            suppressedHistoryKeys.removeAll { it.contains(canonical) }
        }
        if (suppressedCurrentHistoryPath == path) suppressedCurrentHistoryPath = null
        suppressedHistoryKeys.clear()
    }

    private fun shortTitle(title: String, maxChars: Int): String {
        val clean = title.trim()
        return if (clean.length <= maxChars) clean else clean.take(maxChars).trimEnd() + "…"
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

    /* ---------- Нативные экраны библиотеки: избранное, история, кэш (FR-11..FR-14) ---------- */

    private fun setupLibraryUi() {
        libraryOverlay = findViewById(R.id.library_overlay)
        libraryBack = findViewById(R.id.library_back)
        libraryTitle = findViewById(R.id.library_title)
        libraryAction = findViewById(R.id.library_action)
        libraryFiltersScroll = findViewById(R.id.library_filters_scroll)
        libraryFilters = findViewById(R.id.library_filters)
        libraryList = findViewById(R.id.library_list)
        libraryCachePanel = findViewById(R.id.library_cache_panel)
        libraryStatus = findViewById(R.id.library_status)
        libraryStatusText = findViewById(R.id.library_status_text)
        libraryStatusButton = findViewById(R.id.library_status_button)
        libraryLoading = findViewById(R.id.library_loading)
        cacheWebValue = findViewById(R.id.cache_web_value)
        cachePostersValue = findViewById(R.id.cache_posters_value)
        cacheHistoryValue = findViewById(R.id.cache_history_value)
        cacheFavoritesValue = findViewById(R.id.cache_favorites_value)
        cacheClearHistory = findViewById(R.id.cache_clear_history)
        cacheClearFavorites = findViewById(R.id.cache_clear_favorites)
        cacheClearCache = findViewById(R.id.cache_clear_cache)

        starButton.setOnClickListener { onStarClicked() }
        libraryBack.setOnClickListener { handleLibraryBack() }
        libraryAction.setOnClickListener { onLibraryHeaderAction() }
        libraryOverlay.setOnClickListener { /* поглощаем тапы под панелью */ }

        libraryAdapter = LibraryListAdapter(
            context = this,
            posterCache = posterCache,
            posterExecutor = posterExecutor,
            onOpen = { pos -> onLibraryRowOpen(pos) },
            onPrimary = { pos -> onLibraryRowPrimary(pos) },
            onActions = { pos -> onLibraryRowActions(pos) },
        )
        libraryList.adapter = libraryAdapter
        libraryList.itemsCanFocus = true
        libraryList.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScroll(
                view: AbsListView?,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int,
            ) {
                (view as? ListView)?.let { list ->
                    val child = list.getChildAt(0)
                    if (libraryScreen == LibraryScreen.FAVORITES && child != null) {
                        favoritesRestoreTop = child.top
                    } else if (libraryScreen == LibraryScreen.HISTORY && child != null) {
                        historyRestoreTop = child.top
                    }
                }
                if (firstVisibleItem + visibleItemCount < totalItemCount - 6) return
                if (libraryScreen == LibraryScreen.FAVORITES && favoritesHasMore && !favoritesLoading) {
                    loadMoreFavorites()
                } else if (libraryScreen == LibraryScreen.HISTORY && historyHasMore && !historyLoading) {
                    loadMoreHistory()
                }
            }

            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) = Unit
        })

        cacheClearHistory.setOnClickListener { confirmClearHistory() }
        cacheClearFavorites.setOnClickListener { confirmClearFavorites() }
        cacheClearCache.setOnClickListener { confirmClearCache() }
    }

    private fun libraryScreenTitleRes(screen: LibraryScreen): Int = when (screen) {
        LibraryScreen.FAVORITES -> R.string.favorites_title
        LibraryScreen.HISTORY -> R.string.history_title
        LibraryScreen.CACHE -> R.string.cache_title
        else -> R.string.app_name
    }

    private fun openLibraryScreen(
        screen: LibraryScreen,
        fromColdStart: Boolean,
        restoreState: LibraryReturnState? = null,
        keepReturnState: Boolean = false,
    ) {
        if (screen == LibraryScreen.NONE) return
        if (!libraryReady) {
            showLibraryStandaloneError(screen, fromColdStart, restoreState)
            return
        }
        if (libraryScreen != LibraryScreen.NONE) {
            libraryAdapter?.cancelPosters()
        }
        if (!keepReturnState) {
            libraryReturnToState = null
            libraryOpenedCardPath = null
            libraryOpenedCardUrl = null
        }
        libraryUiGeneration++
        val gen = libraryUiGeneration
        closeDrawer(restoreWebFocus = false)
        if (isFullscreenActive()) exitFullscreenInternal()
        libraryScreen = screen
        libraryFromColdStart = fromColdStart
        if (BuildConfig.DEBUG) {
            libraryPerfPending = screen
            libraryPerfStartedAt = SystemClock.uptimeMillis()
        }
        presentLibraryChrome(screen)
        libraryOverlay.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        hideEmptyState()
        menuButton.isVisible = false
        backButton.visibility = View.GONE
        starButton.visibility = View.GONE
        updateCursorVisibility()

        val shouldPause = !pageHadError && !webView.url.isNullOrBlank() &&
            !webView.url.orEmpty().startsWith("about:")
        if (shouldPause) {
            webView.evaluateJavascript("(window.__tvPauseForDialog && window.__tvPauseForDialog()) || '0'") { res ->
                if (gen == libraryUiGeneration && libraryScreen != LibraryScreen.NONE) {
                    libraryPausedPlayback = res?.contains("1") == true
                }
            }
        } else {
            libraryPausedPlayback = false
        }

        when (screen) {
            LibraryScreen.FAVORITES -> {
                if (restoreState != null) {
                    libraryFavoriteFilter = restoreState.filter
                    libraryFavoriteCategoryId = restoreState.categoryId
                    favoritesRestorePos = restoreState.scrollPos
                    favoritesRestoreTop = restoreState.scrollTop
                    favoritesRestoreFocusKey = restoreState.focusKey
                }
                refreshFavoritesData(reset = true, restore = restoreState)
            }
            LibraryScreen.HISTORY -> {
                if (restoreState != null) {
                    historyRestorePos = restoreState.scrollPos
                    historyRestoreTop = restoreState.scrollTop
                    historyRestoreFocusKey = restoreState.focusKey
                }
                refreshHistoryData(reset = true, restore = restoreState)
            }
            LibraryScreen.CACHE -> loadCacheSnapshot()
            LibraryScreen.NONE -> Unit
        }
        libraryBack.post { if (libraryScreen != LibraryScreen.NONE) libraryBack.requestFocus() }
    }

    private fun presentLibraryChrome(screen: LibraryScreen) {
        libraryTitle.setText(libraryScreenTitleRes(screen))
        libraryFiltersScroll.visibility = if (screen == LibraryScreen.FAVORITES) View.VISIBLE else View.GONE
        libraryList.visibility = if (screen == LibraryScreen.FAVORITES || screen == LibraryScreen.HISTORY) View.VISIBLE else View.GONE
        libraryCachePanel.visibility = if (screen == LibraryScreen.CACHE) View.VISIBLE else View.GONE
        libraryLoading.visibility = View.GONE
        libraryStatus.visibility = View.GONE
        libraryAction.visibility = when (screen) {
            LibraryScreen.FAVORITES -> {
                libraryAction.setText(R.string.favorites_categories)
                View.VISIBLE
            }
            LibraryScreen.HISTORY -> {
                libraryAction.setText(R.string.history_clear)
                View.VISIBLE
            }
            else -> View.GONE
        }
    }

    private fun showLibraryStandaloneError(
        screen: LibraryScreen,
        fromColdStart: Boolean,
        restoreState: LibraryReturnState?,
    ) {
        libraryScreen = screen
        libraryFromColdStart = fromColdStart
        libraryUiGeneration++
        presentLibraryChrome(screen)
        libraryOverlay.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        hideEmptyState()
        menuButton.isVisible = false
        backButton.visibility = View.GONE
        starButton.visibility = View.GONE
        updateCursorVisibility()
        libraryList.visibility = View.GONE
        libraryFiltersScroll.visibility = View.GONE
        libraryCachePanel.visibility = View.GONE
        libraryAction.visibility = View.GONE
        showLibraryStatus(
            getString(R.string.library_db_error, formatLibraryError(libraryInitError)),
            getString(R.string.library_db_retry),
        ) {
            pendingLibraryOpen = PendingLibraryOpen(screen, fromColdStart, restoreState)
            hideLibraryStatus()
            initializeLibraryAndStart(null)
        }
    }

    private fun showLibraryStatus(text: String, buttonText: String? = null, action: (() -> Unit)? = null) {
        libraryStatus.visibility = View.VISIBLE
        libraryStatusText.text = text
        if (buttonText != null && action != null) {
            libraryStatusButton.visibility = View.VISIBLE
            libraryStatusButton.text = buttonText
            libraryStatusButton.setOnClickListener { action() }
        } else {
            libraryStatusButton.visibility = View.GONE
            libraryStatusButton.setOnClickListener(null)
        }
    }

    private fun hideLibraryStatus() {
        libraryStatus.visibility = View.GONE
    }

    private fun closeLibraryOverlay(restorePlayback: Boolean) {
        if (libraryScreen == LibraryScreen.NONE && !libraryOverlay.isVisible) return
        val wasPaused = libraryPausedPlayback
        libraryScreen = LibraryScreen.NONE
        libraryUiGeneration++
        libraryAdapter?.cancelPosters()
        libraryAdapter?.clear()
        currentFavoritesList = emptyList()
        currentHistoryList = emptyList()
        favoriteResumeByKey.clear()
        libraryLoading.visibility = View.GONE
        libraryOverlay.visibility = View.GONE
        libraryPausedPlayback = false
        errorView.visibility = if (pageHadError) View.VISIBLE else View.GONE
        if (!pageHadError && emptyStateKind == null) emptyView.visibility = View.GONE
        updateMenuButton()
        updateBackButton()
        updateCursorVisibility()
        updateStarButton()
        if (restorePlayback && wasPaused && !pageHadError) {
            webView.evaluateJavascript(
                "window.__tvResumeAfterDialog && window.__tvResumeAfterDialog();",
                null,
            )
        }
        webView.requestFocus()
    }

    private fun handleLibraryBack() {
        if (libraryScreen == LibraryScreen.NONE) return
        if (libraryFromColdStart) {
            closeLibraryOverlay(restorePlayback = false)
            mirrorManager.cancelStartup()
            loadHomeColdStart()
        } else {
            closeLibraryOverlay(restorePlayback = true)
        }
    }

    private fun focusedLibraryKey(): String? {
        if (libraryScreen == LibraryScreen.NONE || libraryScreen == LibraryScreen.CACHE) return null
        val focused = currentFocus ?: return null
        val pos = libraryList.getPositionForView(focused)
        if (pos < 0) return null
        return libraryAdapter?.itemAt(pos)?.key
    }

    private fun captureLibraryReturnState(): LibraryReturnState = LibraryReturnState(
        screen = libraryScreen,
        filter = libraryFavoriteFilter,
        categoryId = libraryFavoriteCategoryId,
        scrollPos = if (libraryScreen == LibraryScreen.CACHE) 0 else libraryList.firstVisiblePosition,
        scrollTop = if (libraryScreen == LibraryScreen.CACHE) 0 else (libraryList.getChildAt(0)?.top ?: favoritesRestoreTop),
        focusKey = focusedLibraryKey(),
        fromColdStart = libraryFromColdStart,
    )

    private fun onLibraryHeaderAction() {
        when (libraryScreen) {
            LibraryScreen.FAVORITES -> showCategoriesDialog()
            LibraryScreen.HISTORY -> confirmClearHistory()
            else -> Unit
        }
    }

    private fun refreshLibraryUiIfOpen() {
        when (libraryScreen) {
            LibraryScreen.FAVORITES -> refreshFavoritesData(reset = true)
            LibraryScreen.HISTORY -> {
                if (!settings.resumeEnabled) {
                    closeLibraryOverlay(restorePlayback = true)
                    return
                }
                refreshHistoryData(reset = true)
            }
            LibraryScreen.CACHE -> loadCacheSnapshot()
            LibraryScreen.NONE -> Unit
        }
    }

    private fun onLibraryRowOpen(pos: Int) {
        when (libraryScreen) {
            LibraryScreen.FAVORITES -> {
                val fav = currentFavoritesList.getOrNull(pos) ?: return
                openCardFromLibrary(fav.card, null, null)
            }
            LibraryScreen.HISTORY -> {
                val entry = currentHistoryList.getOrNull(pos) ?: return
                openCardFromLibrary(cardRecordFromHistory(entry), null, null)
            }
            else -> Unit
        }
    }

    private fun cardRecordFromHistory(entry: HistoryRecord): CardRecord = CardRecord(
        key = entry.cardKey,
        kind = entry.kind,
        contentId = entry.contentId,
        path = entry.path,
        title = entry.title,
        year = entry.year,
        posterUrl = entry.posterUrl,
        createdAt = entry.updatedAt,
        updatedAt = entry.updatedAt,
    )

    private fun onLibraryRowPrimary(pos: Int) {
        when (libraryScreen) {
            LibraryScreen.FAVORITES -> {
                val fav = currentFavoritesList.getOrNull(pos) ?: return
                if (!settings.resumeEnabled) return
                val resume = favoriteResumeByKey[fav.card.key] ?: return
                openCardFromLibrary(fav.card, resume, null)
            }
            LibraryScreen.HISTORY -> {
                val entry = currentHistoryList.getOrNull(pos) ?: return
                val resume = entry.isResumable && settings.resumeEnabled
                openCardFromLibrary(
                    cardRecordFromHistory(entry),
                    entry,
                    startOver = !resume,
                )
            }
            else -> Unit
        }
    }

    private fun onLibraryRowActions(pos: Int) {
        when (libraryScreen) {
            LibraryScreen.FAVORITES -> {
                val fav = currentFavoritesList.getOrNull(pos) ?: return
                showFavoriteActionsDialog(fav)
            }
            LibraryScreen.HISTORY -> {
                val entry = currentHistoryList.getOrNull(pos) ?: return
                showHistoryActionsDialog(entry)
            }
            else -> Unit
        }
    }

    private fun openCardFromLibrary(card: CardRecord, resume: HistoryRecord?, startOver: Boolean?) {
        if (libraryScreen == LibraryScreen.NONE) return
        val url = UrlPolicy.resolveRelative(currentOrigin(), card.path, rules.allowedHosts)
        if (url == null) {
            Toast.makeText(this, R.string.library_card_open_failed, Toast.LENGTH_LONG).show()
            return
        }
        libraryReturnToState = captureLibraryReturnState()
        libraryOpenedCardPath = card.path
        libraryOpenedCardUrl = url
        closeLibraryOverlay(restorePlayback = false)
        if (resume != null && settings.resumeEnabled) {
            startResume(resume, startOver = startOver == true)
        } else {
            cancelPendingResume(callJs = true)
            pendingStartOverPath = if (startOver == true) card.path else null
            clearHistorySuppressionForPath(card.path)
            mirrorManager.cancelStartup()
            webView.loadUrl(url)
        }
    }

    /* ---------- Избранное ---------- */

    private fun kindLabel(kind: String): String = getString(
        when (kind) {
            "series" -> R.string.library_kind_series
            "cartoons" -> R.string.library_kind_cartoons
            "animation" -> R.string.library_kind_animation
            "documentaries" -> R.string.library_kind_documentaries
            else -> R.string.library_kind_films
        },
    )

    private fun refreshFavoritesData(reset: Boolean, restore: LibraryReturnState? = null) {
        if (libraryScreen != LibraryScreen.FAVORITES) return
        if (!libraryReady) {
            showLibraryStandaloneError(LibraryScreen.FAVORITES, libraryFromColdStart, restore)
            return
        }
        val generation = libraryUiGeneration
        val restorePos = restore?.scrollPos ?: 0
        val initialLimit = if (reset && restorePos > 0) {
            minOf(restorePos + FAVORITES_PAGE_SIZE, 1000)
        } else {
            FAVORITES_PAGE_SIZE
        }
        val resumeEnabled = settings.resumeEnabled
        if (reset) {
            favoritesLoading = true
            favoritesRestorePos = restorePos
            favoritesRestoreTop = restore?.scrollTop ?: favoritesRestoreTop
            favoritesRestoreFocusKey = restore?.focusKey ?: favoritesRestoreFocusKey
            libraryLoading.visibility = View.VISIBLE
            hideLibraryStatus()
            libraryAdapter?.clear()
            currentFavoritesList = emptyList()
            favoriteResumeByKey.clear()
        }
        val filter = libraryFavoriteFilter
        val categoryId = libraryFavoriteCategoryId
        val offset = if (reset) 0 else currentFavoritesList.size
        val focusLimit = pendingListFocusIndex?.let { minOf(it + 1 + FAVORITES_PAGE_SIZE, 1000) } ?: 0
        val limit = if (reset) maxOf(initialLimit, focusLimit) else FAVORITES_PAGE_SIZE
        libraryExecutor.execute {
            val result = runCatching {
                val categories = libraryStore.getCategories()
                val allCount = libraryStore.countFavorites(FavoriteFilterType.ALL)
                val uncategorized = libraryStore.countFavorites(FavoriteFilterType.UNCATEGORIZED)
                val totalFiltered = libraryStore.countFavorites(filter, categoryId)
                val items = libraryStore.listFavorites(filter, categoryId, limit, offset)
                val resumes = HashMap<String, HistoryRecord>()
                if (resumeEnabled) {
                    for (item in items) {
                        libraryStore.latestResumableForCard(item.card.key)?.let { resumes[item.card.key] = it }
                    }
                }
                FavoritesPageResult(categories, allCount, uncategorized, totalFiltered, items, resumes)
            }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (generation != libraryUiGeneration || libraryScreen != LibraryScreen.FAVORITES) return@post
                favoritesLoading = false
                libraryLoading.visibility = View.GONE
                result.onSuccess { page ->
                    val focusIndexAfter = if (reset) {
                        pendingListFocusIndex.also { pendingListFocusIndex = null }
                    } else null
                    libraryCategories = page.categories
                    libraryFavoriteAllCount = page.allCount
                    libraryFavoriteUncategorizedCount = page.uncategorized
                    buildFavoritesFilters(page.categories, page.allCount, page.uncategorized)
                    val rows = page.items.map { fav -> favoriteRowData(fav, page.resumes[fav.card.key], resumeEnabled) }
                    if (reset) {
                        currentFavoritesList = page.items
                        favoriteResumeByKey.clear()
                        favoriteResumeByKey.putAll(page.resumes)
                        favoritesLoaded = page.items.size
                        favoritesHasMore = page.items.size < page.totalFiltered
                        libraryAdapter?.submit(rows)
                    } else {
                        currentFavoritesList = currentFavoritesList + page.items
                        favoriteResumeByKey.putAll(page.resumes)
                        favoritesLoaded += page.items.size
                        favoritesHasMore = favoritesLoaded < page.totalFiltered
                        libraryAdapter?.append(rows)
                    }
                    if (currentFavoritesList.isEmpty()) {
                        if (page.allCount == 0) {
                            showLibraryStatus(
                                "${getString(R.string.favorites_empty_title)}\n${getString(R.string.favorites_empty_message)}",
                                getString(R.string.favorites_empty_catalog),
                            ) { navigateToCatalogFromLibrary() }
                        } else {
                            showLibraryStatus(
                                getString(R.string.favorites_category_empty),
                                getString(R.string.favorites_show_all),
                            ) {
                                libraryFavoriteFilter = FavoriteFilterType.ALL
                                libraryFavoriteCategoryId = null
                                refreshFavoritesData(reset = true)
                            }
                        }
                        if (reset) {
                            scheduleLibraryFocus(null)
                            markLibraryFirstFrame(LibraryScreen.FAVORITES)
                        }
                    } else {
                        hideLibraryStatus()
                        if (reset) {
                            if (restore != null && (restore.scrollPos > 0 || !restore.focusKey.isNullOrBlank())) {
                                restoreFavoritesScroll(restore)
                            } else {
                                scheduleLibraryFocus(focusIndexAfter)
                            }
                            markLibraryFirstFrame(LibraryScreen.FAVORITES)
                        }
                    }
                }.onFailure { error ->
                    if (reset) pendingListFocusIndex = null
                    libraryAdapter?.clear()
                    showLibraryStatus(
                        formatLibraryError(error.message),
                        getString(R.string.library_retry),
                    ) { refreshFavoritesData(reset = true, restore = restore) }
                }
            }
        }
    }

    private fun markLibraryFirstFrame(screen: LibraryScreen) {
        if (!BuildConfig.DEBUG || libraryPerfPending != screen) return
        val list = libraryList
        list.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                list.viewTreeObserver.removeOnPreDrawListener(this)
                if (libraryPerfPending == screen && libraryScreen == screen) {
                    libraryPerfPending = null
                    val elapsed = SystemClock.uptimeMillis() - libraryPerfStartedAt
                    Log.d(
                        "LibraryPerf",
                        "screen=${screen.name} rows=${libraryAdapter?.count ?: 0} " +
                            "elapsed_ms=$elapsed at=${System.currentTimeMillis()}",
                    )
                }
                return true
            }
        })
        list.invalidate()
    }

    private fun scheduleLibraryFocus(desiredIndex: Int?) {
        if (libraryScreen == LibraryScreen.CACHE || libraryScreen == LibraryScreen.NONE) return
        libraryList.post {
            if (libraryScreen != LibraryScreen.FAVORITES && libraryScreen != LibraryScreen.HISTORY) return@post
            val count = libraryAdapter?.count ?: 0
            if (count == 0) {
                if (libraryStatus.visibility == View.VISIBLE &&
                    libraryStatusButton.visibility == View.VISIBLE
                ) {
                    libraryStatusButton.requestFocus()
                } else {
                    libraryBack.requestFocus()
                }
                return@post
            }
            val index = (desiredIndex ?: 0).coerceIn(0, count - 1)
            libraryList.setSelection(index)
            libraryList.post {
                if (libraryScreen != LibraryScreen.FAVORITES && libraryScreen != LibraryScreen.HISTORY) {
                    return@post
                }
                val child = libraryList.getChildAt(index - libraryList.firstVisiblePosition)
                (child?.findViewById<View>(R.id.library_item_main) ?: libraryBack).requestFocus()
            }
        }
    }

    private fun restoreFavoritesScroll(restore: LibraryReturnState?) {
        if (restore == null) return
        if (restore.scrollPos <= 0 && restore.focusKey.isNullOrBlank()) return
        libraryList.post {
            if (libraryScreen != LibraryScreen.FAVORITES) return@post
            if (restore.scrollPos > 0) {
                libraryList.setSelectionFromTop(restore.scrollPos, restore.scrollTop)
            } else if (restore.focusKey.isNullOrBlank()) {
                return@post
            }
            libraryList.postDelayed({
                if (libraryScreen != LibraryScreen.FAVORITES) return@postDelayed
                val key = restore.focusKey
                if (!key.isNullOrBlank()) {
                    val index = currentFavoritesList.indexOfFirst { it.card.key == key }
                    if (index >= 0) {
                        libraryList.setSelectionFromTop(index, restore.scrollTop)
                        libraryList.postDelayed({
                            val child = libraryList.getChildAt(index - libraryList.firstVisiblePosition)
                            val target = child?.findViewById<View>(R.id.library_item_main)
                            (target ?: child ?: libraryBack).requestFocus()
                        }, 120)
                        return@postDelayed
                    }
                }
                val child = libraryList.getChildAt(0)
                (child?.findViewById<View>(R.id.library_item_main) ?: libraryBack).requestFocus()
            }, 180)
        }
    }

    private fun favoriteRowData(
        fav: FavoriteRecord,
        resume: HistoryRecord?,
        resumeEnabled: Boolean,
    ): LibraryRowData {
        val title = fav.card.title.ifBlank { getString(R.string.library_unknown_title) }
        val metaParts = ArrayList<String>()
        metaParts.add(kindLabel(fav.card.kind))
        fav.card.year?.let { metaParts.add(it.toString()) }
        fav.categoryName?.let { metaParts.add(it) }
        val progressVisible = resumeEnabled && resume != null
        val progressText = if (resume != null) {
            if (resume.durationSec > 0) {
                "${formatTime(resume.timeSec)} / ${formatTime(resume.durationSec)}"
            } else {
                formatTime(resume.timeSec)
            }
        } else ""
        return LibraryRowData(
            key = fav.card.key,
            title = title,
            meta = metaParts.joinToString(" · "),
            posterUrl = fav.card.posterUrl,
            primaryLabel = if (resumeEnabled && resume != null) getString(R.string.library_continue) else null,
            progressVisible = progressVisible,
            progressBarVisible = progressVisible && resume != null && resume.durationSec > 0,
            progressText = progressText,
            progressPercent = if (resume != null && resume.durationSec > 0) {
                HistoryRules.progressPercent(resume.timeSec, resume.durationSec)
            } else 0,
        )
    }

    private fun buildFavoritesFilters(
        categories: List<CategoryRecord>,
        allCount: Int,
        uncategorizedCount: Int,
    ) {
        libraryFilters.removeAllViews()
        fun addFilter(label: String, active: Boolean, onClick: () -> Unit) {
            val density = resources.displayMetrics.density
            val button = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                minHeight = (48 * density).toInt()
                minimumWidth = 0
                isSelected = active
                setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
                background = getDrawable(R.drawable.bg_filter_chip)
                setTextColor(if (active) Color.parseColor("#FFFF9A4A") else Color.WHITE)
                setOnClickListener { onClick() }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * density).toInt(),
            )
            params.marginEnd = (6 * density).toInt()
            libraryFilters.addView(button, params)
        }
        addFilter(
            getString(R.string.favorites_all, allCount),
            libraryFavoriteFilter == FavoriteFilterType.ALL,
        ) {
            libraryFavoriteFilter = FavoriteFilterType.ALL
            libraryFavoriteCategoryId = null
            refreshFavoritesData(reset = true)
        }
        addFilter(
            getString(R.string.favorites_uncategorized, uncategorizedCount),
            libraryFavoriteFilter == FavoriteFilterType.UNCATEGORIZED,
        ) {
            libraryFavoriteFilter = FavoriteFilterType.UNCATEGORIZED
            libraryFavoriteCategoryId = null
            refreshFavoritesData(reset = true)
        }
        for (category in categories) {
            addFilter(
                getString(R.string.favorites_category, category.name, category.count),
                libraryFavoriteFilter == FavoriteFilterType.CATEGORY &&
                    libraryFavoriteCategoryId == category.id,
            ) {
                libraryFavoriteFilter = FavoriteFilterType.CATEGORY
                libraryFavoriteCategoryId = category.id
                refreshFavoritesData(reset = true)
            }
        }
    }

    private fun loadMoreFavorites() {
        if (libraryScreen != LibraryScreen.FAVORITES || !favoritesHasMore || favoritesLoading) return
        refreshFavoritesData(reset = false)
    }

    /**
     * Компактный список действий поверх WebView: на 800×454 штатный
     * AlertDialog с заголовком и кнопкой «Отмена» оставляет списку ~39 dp,
     * поэтому здесь собственный диалог с прокруткой и строками по 48 dp.
     * Back/тап вне закрывают диалог; onChoose вызывается до закрытия, чтобы
     * вложенные диалоги плеера не сбрасывали паузу между окнами.
     */
    private fun showActionListDialog(
        title: String,
        labels: List<String>,
        initialFocusIndex: Int = 0,
        onDismiss: (() -> Unit)? = null,
        onChoose: (Int) -> Unit,
    ) {
        if (labels.isEmpty()) return
        val density = resources.displayMetrics.density
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_action_list)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setCancelable(true)
        if (onDismiss != null) dialog.setOnDismissListener { onDismiss() }
        val titleView = dialog.findViewById<TextView>(R.id.action_dialog_title)
        val scroll = dialog.findViewById<ScrollView>(R.id.action_dialog_scroll)
        val list = dialog.findViewById<LinearLayout>(R.id.action_dialog_list)
        titleView.text = title
        val widthPx = minOf(
            (resources.displayMetrics.widthPixels * 0.9f).toInt(),
            (560 * density).toInt(),
        ).coerceAtLeast((280 * density).toInt())
        val horizontalPadding = (24 * density).toInt()
        val titleWidth = (widthPx - horizontalPadding - (16 * density).toInt())
            .coerceAtLeast((120 * density).toInt())
        titleView.measure(
            View.MeasureSpec.makeMeasureSpec(titleWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val titleHeight = titleView.measuredHeight.coerceAtLeast((24 * density).toInt())
        val rowHeight = (48 * density).toInt()
        var chosen = false
        labels.forEachIndexed { index, label ->
            val row = TextView(this).apply {
                text = label
                textSize = 16f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * density).toInt(), 0, (16 * density).toInt(), 0)
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                isClickable = true
                background = getDrawable(R.drawable.bg_library_item)
                setOnClickListener {
                    if (chosen) return@setOnClickListener
                    chosen = true
                    onChoose(index)
                    dialog.dismiss()
                }
            }
            list.addView(
                row,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rowHeight),
            )
        }
        val activityRoot = findViewById<View>(R.id.root)
        val insets = ViewCompat.getRootWindowInsets(activityRoot)
        val safeHeight = if (insets != null && activityRoot.height > 0) {
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            (activityRoot.height - bars.top - bars.bottom).coerceAtLeast((120 * density).toInt())
        } else {
            (resources.displayMetrics.heightPixels - (56 * density).toInt())
                .coerceAtLeast((120 * density).toInt())
        }
        val verticalPaddingPx = (8 * density).toInt() + (2 * density).toInt()
        // Оставляем запас под системные панели/отступы окна диалога: иначе на
        // 800x454 длинный список (например, меню «Плеер» с таймером) обрезался
        // снизу и последние пункты были недостижимы.
        val windowMarginPx = if (labels.size >= 5) (72 * density).toInt() else 0
        val maxListHeight = (safeHeight - titleHeight - verticalPaddingPx - windowMarginPx)
            .coerceAtLeast(rowHeight * 2)
        val desiredListHeight = labels.size * rowHeight
        val scrollParams = scroll.layoutParams
        scrollParams.height = minOf(desiredListHeight, maxListHeight)
        scroll.layoutParams = scrollParams
        dialog.show()
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        list.post {
            val index = initialFocusIndex.coerceIn(0, labels.lastIndex)
            val child = list.getChildAt(index)
            child?.requestFocus()
            if (index > 0 && child != null) {
                scroll.postDelayed({
                    if (index > 0) {
                        val target = list.getChildAt(index) ?: return@postDelayed
                        scroll.smoothScrollTo(0, target.top)
                        val rect = Rect(0, 0, target.width, target.height)
                        target.requestRectangleOnScreen(rect, false)
                    }
                }, 60)
            }
        }
    }

    private fun showConfirmDialog(
        titleText: String,
        messageText: String,
        positiveLabel: CharSequence,
        onConfirm: () -> Unit,
    ) {
        val density = resources.displayMetrics.density
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_confirm)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setCancelable(true)
        val titleView = dialog.findViewById<TextView>(R.id.confirm_dialog_title)
        val scroll = dialog.findViewById<ScrollView>(R.id.confirm_dialog_scroll)
        val messageView = dialog.findViewById<TextView>(R.id.confirm_dialog_message)
        val cancel = dialog.findViewById<Button>(R.id.confirm_dialog_cancel)
        val ok = dialog.findViewById<Button>(R.id.confirm_dialog_ok)
        titleView.text = titleText
        messageView.text = messageText
        ok.text = positiveLabel
        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }
        val widthPx = minOf(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (560 * density).toInt(),
        ).coerceAtLeast((280 * density).toInt())
        val innerWidth = (widthPx - (20 * density).toInt()).coerceAtLeast((160 * density).toInt())
        titleView.measure(
            View.MeasureSpec.makeMeasureSpec(innerWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        messageView.measure(
            View.MeasureSpec.makeMeasureSpec(innerWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val titleHeight = titleView.measuredHeight.coerceAtLeast((20 * density).toInt())
        val messageHeight = messageView.measuredHeight.coerceAtLeast((20 * density).toInt())
        val activityRoot = findViewById<View>(R.id.root)
        val insets = ViewCompat.getRootWindowInsets(activityRoot)
        val safeHeight = if (insets != null && activityRoot.height > 0) {
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            (activityRoot.height - bars.top - bars.bottom).coerceAtLeast((120 * density).toInt())
        } else {
            (resources.displayMetrics.heightPixels - (56 * density).toInt())
                .coerceAtLeast((120 * density).toInt())
        }
        val fixedHeight = (20 * density).toInt() + titleHeight + (4 * density).toInt() +
            (48 * density).toInt() + (6 * density).toInt()
        val maxMessageHeight = (safeHeight - fixedHeight).coerceAtLeast((48 * density).toInt())
        val scrollParams = scroll.layoutParams
        scrollParams.height = minOf(messageHeight, maxMessageHeight)
        scroll.layoutParams = scrollParams
        dialog.show()
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        cancel.post { cancel.requestFocus() }
    }

    private fun showFavoriteActionsDialog(fav: FavoriteRecord) {
        val title = fav.card.title.ifBlank { getString(R.string.library_unknown_title) }
        val actions = ArrayList<String>()
        val runs = ArrayList<() -> Unit>()
        if (settings.resumeEnabled && favoriteResumeByKey[fav.card.key] != null) {
            actions.add(getString(R.string.library_continue))
            runs.add { openCardFromLibrary(fav.card, favoriteResumeByKey[fav.card.key], null) }
        }
        actions.add(getString(R.string.library_open_card))
        runs.add { openCardFromLibrary(fav.card, null, null) }
        actions.add(getString(R.string.favorites_move_title))
        runs.add { showMoveFavoriteDialog(fav) }
        actions.add(getString(R.string.favorites_delete_action))
        runs.add { removeFavoriteWithUndo(fav.card.key) }
        showActionListDialog(title, actions) { which ->
            runs.getOrNull(which)?.invoke()
        }
    }

    private fun showMoveFavoriteDialog(fav: FavoriteRecord) {
        val categories = libraryCategories
        val labels = ArrayList<String>()
        val ids = ArrayList<Long?>()
        labels.add(getString(R.string.favorites_move_uncategorized))
        ids.add(null)
        for (category in categories) {
            labels.add(category.name)
            ids.add(category.id)
        }
        showActionListDialog(
            title = getString(R.string.favorites_move_title),
            labels = labels,
        ) { which ->
            val targetId = ids.getOrNull(which)
            runLibraryIoResult(
                work = { libraryStore.setFavoriteCategory(fav.card.key, targetId) },
                onSuccess = { moved ->
                    if (moved) Toast.makeText(this, R.string.favorites_moved, Toast.LENGTH_SHORT).show()
                    refreshFavoritesData(reset = true)
                },
                onError = { Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show() },
            )
        }
    }

    private fun showCategoriesDialog() {
        val items = ArrayList<String>()
        items.add(getString(R.string.favorites_category_new))
        for (c in libraryCategories) {
            items.add("${c.name} (${c.count})")
        }
        showActionListDialog(
            title = getString(R.string.favorites_categories_title),
            labels = items,
        ) { which ->
            if (which == 0) {
                showCategoryEditDialog(null)
            } else {
                val category = libraryCategories.getOrNull(which - 1) ?: return@showActionListDialog
                showCategoryActionsDialog(category)
            }
        }
    }

    private fun showCategoryActionsDialog(category: CategoryRecord) {
        val actions = listOf(
            getString(R.string.favorites_category_rename),
            getString(R.string.favorites_category_delete),
        )
        showActionListDialog(
            title = category.name,
            labels = actions,
        ) { which ->
            if (which == 0) {
                showCategoryEditDialog(category)
            } else {
                confirmDeleteCategory(category)
            }
        }
    }

    private fun showTextInputDialog(
        hint: String,
        initialText: String,
        imeAction: Int,
        positiveLabelRes: Int,
        onCancel: (() -> Unit)? = null,
        onSubmit: (text: String, dialog: Dialog, input: EditText, setBusy: (Boolean) -> Unit) -> Unit,
    ) {
        val density = resources.displayMetrics.density
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_text_input)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setCancelable(true)
        if (onCancel != null) dialog.setOnCancelListener { onCancel() }
        val input = dialog.findViewById<EditText>(R.id.text_dialog_input)
        val cancel = dialog.findViewById<Button>(R.id.text_dialog_cancel)
        val ok = dialog.findViewById<Button>(R.id.text_dialog_ok)
        ok.setText(positiveLabelRes)
        input.hint = hint
        input.setText(initialText)
        if (initialText.isNotEmpty()) input.setSelection(input.text.length)
        input.imeOptions = imeAction or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == imeAction || actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_SEARCH
            ) {
                ok.performClick()
                true
            } else {
                false
            }
        }
        fun setBusy(busy: Boolean) {
            input.isEnabled = !busy
            cancel.isEnabled = !busy
            ok.isEnabled = !busy
            ok.alpha = if (busy) 0.5f else 1f
        }
        cancel.setOnClickListener {
            dialog.dismiss()
            onCancel?.invoke()
        }
        ok.setOnClickListener {
            onSubmit(input.text.toString(), dialog, input, ::setBusy)
        }
        dialog.setOnShowListener {
            input.requestFocus()
            input.postDelayed({
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }, 100)
        }
        dialog.show()
        val widthPx = minOf(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (560 * density).toInt(),
        ).coerceAtLeast((300 * density).toInt())
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    private fun showCategoryEditDialog(category: CategoryRecord?) {
        showTextInputDialog(
            hint = getString(R.string.favorites_category_name_hint),
            initialText = category?.name.orEmpty(),
            imeAction = EditorInfo.IME_ACTION_DONE,
            positiveLabelRes = R.string.action_ok,
        ) { raw, dialog, input, setBusy ->
            val existingNames = libraryCategories
                .filter { it.id != category?.id }
                .map { it.name }
            val err = CategoryNameValidator.validate(raw, existingNames)
            if (err != null) {
                input.error = getString(categoryErrorRes(err))
                input.requestFocus()
            } else {
                val name = CategoryNameValidator.normalize(raw)
                setBusy(true)
                if (category == null) {
                    runLibraryIoResult(
                        work = { libraryStore.createCategory(name) },
                        onSuccess = {
                            setBusy(false)
                            dialog.dismiss()
                            Toast.makeText(this, R.string.favorites_category_created, Toast.LENGTH_SHORT).show()
                            refreshFavoritesData(reset = true)
                        },
                        onError = { message ->
                            setBusy(false)
                            Toast.makeText(this, categoryOperationError(message), Toast.LENGTH_LONG).show()
                        },
                    )
                } else {
                    runLibraryIoResult(
                        work = { libraryStore.renameCategory(category.id, name) },
                        onSuccess = {
                            setBusy(false)
                            dialog.dismiss()
                            Toast.makeText(this, R.string.favorites_category_renamed, Toast.LENGTH_SHORT).show()
                            refreshFavoritesData(reset = true)
                        },
                        onError = { message ->
                            setBusy(false)
                            Toast.makeText(this, categoryOperationError(message), Toast.LENGTH_LONG).show()
                        },
                    )
                }
            }
        }
    }

    private fun categoryErrorRes(error: CategoryNameError): Int = when (error) {
        CategoryNameError.EMPTY -> R.string.category_name_empty
        CategoryNameError.TOO_LONG -> R.string.category_name_too_long
        CategoryNameError.INVALID_CHARS -> R.string.category_name_invalid
        CategoryNameError.RESERVED -> R.string.category_name_reserved
        CategoryNameError.DUPLICATE -> R.string.category_name_duplicate
    }

    private fun categoryOperationError(message: String): String {
        val error = runCatching { CategoryNameError.valueOf(message) }.getOrNull()
        return if (error != null) getString(categoryErrorRes(error)) else message
    }

    private fun confirmDeleteCategory(category: CategoryRecord) {
        showConfirmDialog(
            titleText = getString(R.string.favorites_category_delete_title),
            messageText = getString(R.string.favorites_category_delete_message, category.name),
            positiveLabel = getString(R.string.favorites_category_delete_confirm),
        ) {
            runLibraryIoResult(
                work = { libraryStore.deleteCategory(category.id) },
                onSuccess = { moved ->
                    Toast.makeText(this, R.string.favorites_category_deleted, Toast.LENGTH_LONG).show()
                    if (libraryFavoriteFilter == FavoriteFilterType.CATEGORY &&
                        libraryFavoriteCategoryId == category.id
                    ) {
                        libraryFavoriteFilter = FavoriteFilterType.ALL
                        libraryFavoriteCategoryId = null
                    }
                    refreshFavoritesData(reset = true)
                },
                onError = { Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show() },
            )
        }
    }

    private fun navigateToCatalogFromLibrary() {
        val wasCold = libraryFromColdStart
        closeLibraryOverlay(restorePlayback = false)
        mirrorManager.cancelStartup()
        if (wasCold) {
            loadHomeColdStart()
        } else {
            webView.loadUrl(currentOrigin() + "/")
        }
    }

    /* ---------- История ---------- */

    private fun historyMeta(entry: HistoryRecord): String {
        val parts = ArrayList<String>()
        if (entry.season.isNotBlank() || entry.episode.isNotBlank()) {
            parts.add(
                getString(
                    R.string.history_season_episode,
                    entry.season.ifBlank { "—" },
                    entry.episode.ifBlank { "—" },
                ),
            )
        }
        if (entry.translatorName.isNotBlank()) parts.add(entry.translatorName)
        entry.year?.let { if (parts.isEmpty()) parts.add(kindLabel(entry.kind)) }
        val date = formatDate(entry.updatedAt)
        if (date.isNotBlank()) parts.add(date)
        if (entry.finished) parts.add(getString(R.string.history_watched))
        return parts.joinToString(" · ")
    }

    private fun formatDate(timestamp: Long): String {
        if (timestamp <= 0) return ""
        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))
    }

    private fun historyRowData(entry: HistoryRecord): LibraryRowData {
        val title = entry.title.ifBlank { getString(R.string.library_unknown_title) }
        val resumable = settings.resumeEnabled && entry.isResumable
        val progressVisible = entry.durationSec > 0
        val progressText = if (entry.durationSec > 0) {
            "${formatTime(entry.timeSec)} / ${formatTime(entry.durationSec)}"
        } else {
            formatTime(entry.timeSec)
        }
        return LibraryRowData(
            key = entry.historyKey,
            title = title,
            meta = historyMeta(entry),
            posterUrl = entry.posterUrl,
            primaryLabel = if (resumable) getString(R.string.history_continue) else getString(R.string.history_start_over),
            progressVisible = true,
            progressBarVisible = entry.durationSec > 0,
            progressText = progressText,
            progressPercent = if (entry.durationSec > 0) {
                HistoryRules.progressPercent(entry.timeSec, entry.durationSec)
            } else 0,
        )
    }

    private fun refreshHistoryData(reset: Boolean, restore: LibraryReturnState? = null) {
        if (libraryScreen != LibraryScreen.HISTORY) return
        if (!libraryReady) {
            showLibraryStandaloneError(LibraryScreen.HISTORY, libraryFromColdStart, restore)
            return
        }
        val generation = libraryUiGeneration
        val restorePos = restore?.scrollPos ?: 0
        val restoreLimit = if (reset && restorePos > 0) {
            minOf(restorePos + HISTORY_PAGE_SIZE, MAX_HISTORY_ENTRIES)
        } else {
            HISTORY_PAGE_SIZE
        }
        val focusLimit = pendingListFocusIndex?.let {
            minOf(it + 1 + HISTORY_PAGE_SIZE, MAX_HISTORY_ENTRIES)
        } ?: 0
        val limit = if (reset) maxOf(restoreLimit, focusLimit) else HISTORY_PAGE_SIZE
        if (reset) {
            historyLoading = true
            historyRestorePos = restorePos
            historyRestoreTop = restore?.scrollTop ?: historyRestoreTop
            historyRestoreFocusKey = restore?.focusKey ?: historyRestoreFocusKey
            libraryLoading.visibility = View.VISIBLE
            hideLibraryStatus()
            libraryAdapter?.clear()
            currentHistoryList = emptyList()
        }
        val offset = if (reset) 0 else currentHistoryList.size
        val requestLimit = if (reset) limit else HISTORY_PAGE_SIZE
        libraryExecutor.execute {
            val result = runCatching {
                val total = libraryStore.countHistory()
                val items = libraryStore.listHistory(limit = requestLimit, offset = offset)
                Pair(total, items)
            }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (generation != libraryUiGeneration || libraryScreen != LibraryScreen.HISTORY) return@post
                historyLoading = false
                libraryLoading.visibility = View.GONE
                result.onSuccess { (total, items) ->
                    val focusIndexAfter = if (reset) {
                        pendingListFocusIndex.also { pendingListFocusIndex = null }
                    } else null
                    val rows = items.map { historyRowData(it) }
                    if (reset) {
                        currentHistoryList = items
                        historyLoaded = items.size
                        historyHasMore = items.size < total
                        libraryAdapter?.submit(rows)
                    } else {
                        currentHistoryList = currentHistoryList + items
                        historyLoaded += items.size
                        historyHasMore = historyLoaded < total
                        libraryAdapter?.append(rows)
                    }
                    if (currentHistoryList.isEmpty()) {
                        showLibraryStatus(
                            "${getString(R.string.history_empty_title)}\n${getString(R.string.history_empty_message)}",
                        )
                        if (reset) {
                            scheduleLibraryFocus(null)
                            markLibraryFirstFrame(LibraryScreen.HISTORY)
                        }
                    } else {
                        hideLibraryStatus()
                        if (reset) {
                            markLibraryFirstFrame(LibraryScreen.HISTORY)
                            if (restore != null) {
                                val restored = restore
                                libraryList.post {
                                    if (libraryScreen != LibraryScreen.HISTORY) return@post
                                    if (restored.scrollPos > 0) {
                                        libraryList.setSelectionFromTop(restored.scrollPos, restored.scrollTop)
                                    }
                                    libraryList.postDelayed({
                                        if (libraryScreen != LibraryScreen.HISTORY) return@postDelayed
                                        val key = restored.focusKey
                                        val index = if (!key.isNullOrBlank()) {
                                            currentHistoryList.indexOfFirst { it.historyKey == key }
                                        } else -1
                                        if (index >= 0) {
                                            libraryList.setSelectionFromTop(index, restored.scrollTop)
                                            libraryList.postDelayed({
                                                val child = libraryList.getChildAt(index - libraryList.firstVisiblePosition)
                                                (child?.findViewById<View>(R.id.library_item_main) ?: libraryBack).requestFocus()
                                            }, 120)
                                        } else {
                                            val child = libraryList.getChildAt(0)
                                            (child?.findViewById<View>(R.id.library_item_main) ?: libraryBack).requestFocus()
                                        }
                                    }, if (restored.scrollPos > 0) 180 else 40)
                                }
                            } else {
                                scheduleLibraryFocus(focusIndexAfter)
                            }
                        }
                    }
                }.onFailure { error ->
                    if (reset) pendingListFocusIndex = null
                    libraryAdapter?.clear()
                    showLibraryStatus(
                        formatLibraryError(error.message),
                        getString(R.string.library_retry),
                    ) { refreshHistoryData(reset = true, restore = restore) }
                }
            }
        }
    }

    private fun loadMoreHistory() {
        if (libraryScreen != LibraryScreen.HISTORY || !historyHasMore || historyLoading) return
        refreshHistoryData(reset = false)
    }

    private fun showHistoryActionsDialog(entry: HistoryRecord) {
        val actions = ArrayList<String>()
        val runs = ArrayList<() -> Unit>()
        if (settings.resumeEnabled && entry.isResumable) {
            actions.add(getString(R.string.history_continue))
            runs.add { openCardFromLibrary(cardRecordFromHistory(entry), entry, null) }
        }
        actions.add(getString(R.string.history_start_over))
        runs.add { openCardFromLibrary(cardRecordFromHistory(entry), entry, startOver = true) }
        actions.add(getString(R.string.history_open_card))
        runs.add {
            openCardFromLibrary(cardRecordFromHistory(entry), null, null)
        }
        actions.add(getString(R.string.history_delete_action))
        runs.add { deleteHistoryWithUndo(entry) }
        showActionListDialog(
            title = entry.title.ifBlank { getString(R.string.library_unknown_title) },
            labels = actions,
        ) { which ->
            runs.getOrNull(which)?.invoke()
        }
    }

    private fun deleteHistoryWithUndo(entry: HistoryRecord) {
        val currentPath = currentPageUrl?.let {
            UrlPolicy.parseAllowedUrl(it, rules.allowedHosts)?.path?.let { p -> UrlPolicy.canonicalTitlePath(p) }
        }
        val suppressCurrent = currentPath == entry.path
        val previousSuppressedPath = suppressedCurrentHistoryPath
        val keyWasSuppressed = suppressedHistoryKeys.contains(entry.historyKey)
        if (suppressCurrent) {
            suppressedCurrentHistoryPath = entry.path
            suppressedHistoryKeys.add(entry.historyKey)
        }
        val indexBefore = currentHistoryList.indexOfFirst { it.id == entry.id }
        if (libraryScreen == LibraryScreen.HISTORY) {
            pendingListFocusIndex = indexBefore.takeIf { it >= 0 }
        }
        if (pendingResume?.entry?.historyKey == entry.historyKey) cancelPendingResume(callJs = true)
        fun rollbackSuppression() {
            if (!suppressCurrent) return
            suppressedCurrentHistoryPath = previousSuppressedPath
            if (!keyWasSuppressed) suppressedHistoryKeys.remove(entry.historyKey)
        }
        runLibraryIoResult(
            work = { libraryStore.deleteHistory(entry.id) },
            onSuccess = { removed ->
                if (removed == null) {
                    rollbackSuppression()
                    if (libraryScreen == LibraryScreen.HISTORY) pendingListFocusIndex = null
                    return@runLibraryIoResult
                }
                refreshLatestResumable()
                refreshHistoryData(reset = true)
                showUndoSnackbar(R.string.history_deleted) {
                    if (libraryScreen == LibraryScreen.HISTORY) {
                        pendingListFocusIndex = indexBefore.takeIf { it >= 0 }
                    }
                    runLibraryIoResult(
                        work = { libraryStore.restoreHistory(removed) },
                        onSuccess = {
                            suppressedHistoryKeys.remove(entry.historyKey)
                            if (suppressedCurrentHistoryPath == entry.path) suppressedCurrentHistoryPath = null
                            refreshLatestResumable()
                            refreshHistoryData(reset = true)
                        },
                        onError = { Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show() },
                    )
                }
            },
            onError = {
                rollbackSuppression()
                if (libraryScreen == LibraryScreen.HISTORY) pendingListFocusIndex = null
                Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
            },
        )
    }

    private fun confirmClearHistory() {
        if (!libraryReady) return
        val count = cacheSnapshot?.historyCount ?: 0
        if (libraryScreen == LibraryScreen.HISTORY && currentHistoryList.isEmpty() && count == 0) {
            Toast.makeText(this, R.string.history_empty_clear, Toast.LENGTH_SHORT).show()
            return
        }
        showConfirmDialog(
            titleText = getString(R.string.history_clear_title),
            messageText = getString(R.string.history_clear_message),
            positiveLabel = getString(R.string.history_clear_confirm),
        ) { clearHistoryNow() }
    }

    private fun clearHistoryNow() {
        if (clearHistoryInFlight) return
        clearHistoryInFlight = true
        cancelPendingResume(callJs = true)
        val gen = libraryUiGeneration
        val currentPath = currentPageUrl?.let {
            UrlPolicy.parseAllowedUrl(it, rules.allowedHosts)?.path?.let { p -> UrlPolicy.canonicalTitlePath(p) }
        }
        if (libraryScreen == LibraryScreen.HISTORY) pendingListFocusIndex = null
        libraryExecutor.execute {
            val result = runCatching {
                val deleted = libraryStore.clearHistory()
                legacyMigration.clearLegacyRemainder()
                val route = settings.lastRoute
                if (route != null) {
                    val isCard = UrlPolicy.canonicalTitlePath(route.substringBefore('?')) != null
                    if (isCard) settings.lastRoute = null
                }
                deleted
            }
            menuHandler.post {
                if (isFinishing || isDestroyed) {
                    clearHistoryInFlight = false
                    return@post
                }
                result.onSuccess {
                    if (currentPath != null) suppressedCurrentHistoryPath = currentPath
                    suppressedHistoryKeys.clear()
                    clearHistoryInFlight = false
                    latestResumableEntry = null
                    updateResumeItem()
                    Toast.makeText(this, R.string.history_cleared, Toast.LENGTH_SHORT).show()
                    if (libraryScreen == LibraryScreen.HISTORY && gen == libraryUiGeneration) {
                        refreshHistoryData(reset = true)
                    }
                    if (libraryScreen == LibraryScreen.CACHE) {
                        cacheSnapshot = cacheSnapshot?.copy(historyCount = 0)
                        loadCacheSnapshot()
                    }
                }.onFailure {
                    clearHistoryInFlight = false
                    Toast.makeText(
                        this,
                        getString(R.string.library_db_error, it.message ?: ""),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    /* ---------- Кэш и данные ---------- */

    private fun loadCacheSnapshot() {
        if (libraryScreen != LibraryScreen.CACHE) return
        if (!libraryReady) {
            showLibraryStandaloneError(LibraryScreen.CACHE, libraryFromColdStart, null)
            return
        }
        val generation = libraryUiGeneration
        cacheWebValue.text = getString(R.string.cache_size_unavailable)
        cachePostersValue.text = getString(R.string.cache_loading)
        cacheHistoryValue.text = getString(R.string.cache_history_value, 0)
        cacheFavoritesValue.text = getString(R.string.cache_favorites_value, 0, 0)
        libraryExecutor.execute {
            val result = runCatching { cacheManager.snapshot() }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (generation != libraryUiGeneration || libraryScreen != LibraryScreen.CACHE) return@post
                result.onSuccess { snap ->
                    cacheSnapshot = snap
                    cacheWebValue.text = getString(R.string.cache_size_unavailable)
                    cachePostersValue.text = getString(
                        R.string.cache_posters_value,
                        CacheManager.formatBytes(snap.thumbBytes),
                        CacheManager.formatBytes(snap.thumbLimitBytes),
                        snap.thumbCount,
                    )
                    cacheHistoryValue.text = getString(R.string.cache_history_value, snap.historyCount)
                    cacheFavoritesValue.text = getString(
                        R.string.cache_favorites_value,
                        snap.favoritesCount,
                        snap.categoriesCount,
                    )
                }.onFailure { error ->
                    cachePostersValue.text = formatLibraryError(error.message)
                    Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun confirmClearCache() {
        showConfirmDialog(
            titleText = getString(R.string.cache_clear_title),
            messageText = getString(R.string.cache_clear_message),
            positiveLabel = getString(R.string.cache_clear_confirm),
        ) { clearCacheNow() }
    }

    private fun clearCacheNow() {
        libraryAdapter?.cancelPosters()
        if (libraryScreen == LibraryScreen.FAVORITES) {
            libraryAdapter?.cancelPosters()
        }
        var webOk = true
        try {
            // Штатная очистка HTTP-кэша WebView на UI-потоке; cookies/WebStorage не трогаем.
            webView.clearCache(true)
        } catch (e: Exception) {
            webOk = false
        }
        val gen = libraryUiGeneration
        libraryExecutor.execute {
            val thumbsOk = runCatching { cacheManager.clearThumbnails() }.getOrDefault(false)
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                val ok = webOk && thumbsOk
                Toast.makeText(
                    this,
                    if (ok) R.string.cache_cleared else R.string.cache_clear_partial,
                    Toast.LENGTH_LONG,
                ).show()
                if (libraryScreen == LibraryScreen.CACHE && gen == libraryUiGeneration) {
                    loadCacheSnapshot()
                }
            }
        }
    }

    private fun confirmClearFavorites() {
        showConfirmDialog(
            titleText = getString(R.string.favorites_clear_title),
            messageText = getString(R.string.favorites_clear_message),
            positiveLabel = getString(R.string.favorites_clear_confirm),
        ) { clearFavoritesNow() }
    }

    private fun clearFavoritesNow() {
        libraryExecutor.execute {
            val result = runCatching { libraryStore.clearFavorites() }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                result.onSuccess { count ->
                    Toast.makeText(
                        this,
                        if (count > 0) R.string.favorites_cleared else R.string.favorites_clear_empty,
                        Toast.LENGTH_LONG,
                    ).show()
                    if (currentCardMeta != null && libraryReady) {
                        val meta = currentCardMeta
                        libraryExecutor.execute {
                            val fav = runCatching { libraryStore.isFavoriteForMeta(meta!!) }.getOrDefault(false)
                            menuHandler.post {
                                if (currentCardMeta == meta) {
                                    starCurrentFavorite = fav
                                    updateStarButton()
                                }
                            }
                        }
                    }
                    refreshLatestResumable()
                    if (libraryScreen == LibraryScreen.CACHE) {
                        cacheSnapshot = cacheSnapshot?.copy(favoritesCount = 0)
                        loadCacheSnapshot()
                    } else if (libraryScreen == LibraryScreen.FAVORITES) {
                        refreshFavoritesData(reset = true)
                    }
                }.onFailure {
                    Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun applyPendingResumeLegacy() = Unit

    private data class FavoritesPageResult(
        val categories: List<CategoryRecord>,
        val allCount: Int,
        val uncategorized: Int,
        val totalFiltered: Int,
        val items: List<FavoriteRecord>,
        val resumes: Map<String, HistoryRecord>,
    )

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
        if (::libraryOverlay.isInitialized && libraryScreen != LibraryScreen.NONE) {
            menuButton.isVisible = false
            updateBackButton()
            updateStarButton()
            return
        }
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
            libraryScreen == LibraryScreen.NONE &&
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
                } else {
                    showSearchDialog()
                }
            }
        }, 260)
    }

    private fun showSearchDialog(coldStart: Boolean = false, initialQuery: String? = null) {
        if (drawerOpen) closeDrawer()
        if (isFullscreenActive()) exitFullscreenInternal()
        closeSearchDialog()
        searchDialogSubmitted = false
        searchDialogColdStart = coldStart
        val token = ++searchDialogToken
        val density = resources.displayMetrics.density
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_search)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setCancelable(true)
        val input = dialog.findViewById<EditText>(R.id.search_dialog_input)
        val cancel = dialog.findViewById<Button>(R.id.search_dialog_cancel)
        val ok = dialog.findViewById<Button>(R.id.search_dialog_ok)
        val clear = dialog.findViewById<Button>(R.id.search_dialog_clear)
        val scroll = dialog.findViewById<ScrollView>(R.id.search_dialog_scroll)
        val list = dialog.findViewById<LinearLayout>(R.id.search_dialog_list)
        searchDialog = dialog
        searchDialogInput = input
        searchDialogScroll = scroll
        searchDialogList = list
        searchDialogClear = clear
        currentSearchHistory = emptyList()
        input.hint = getString(R.string.search_hint)
        if (!initialQuery.isNullOrEmpty()) {
            val normalized = SearchHistoryRules.normalize(initialQuery).orEmpty()
            input.setText(normalized)
            input.setSelection(input.text.length)
        }
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                ok.performClick()
                true
            } else {
                false
            }
        }
        input.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                val first = list.getChildAt(0)
                if (first != null) {
                    first.requestFocus()
                    return@setOnKeyListener true
                }
            }
            false
        }
        dialog.setOnCancelListener {
            if (token != searchDialogToken) return@setOnCancelListener
            val wasSubmitted = searchDialogSubmitted
            searchDialogSubmitted = true
            dialog.dismiss()
            if (!wasSubmitted && coldStart) loadHomeColdStart()
        }
        dialog.setOnDismissListener {
            if (searchDialog === dialog) {
                searchDialog = null
                searchDialogInput = null
                searchDialogScroll = null
                searchDialogList = null
                searchDialogClear = null
                searchDialogToken++
                searchDialogListGeneration++
                currentSearchHistory = emptyList()
            }
        }
        cancel.setOnClickListener { dialog.cancel() }
        ok.setOnClickListener {
            if (searchDialog !== dialog || token != searchDialogToken) return@setOnClickListener
            submitSearchFromDialog(input.text.toString(), dialog, token, coldStart)
        }
        clear.setOnClickListener {
            if (searchDialog !== dialog || token != searchDialogToken) return@setOnClickListener
            confirmClearSearchHistory(dialog, token, coldStart)
        }
        val widthPx = minOf(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (560 * density).toInt(),
        ).coerceAtLeast((300 * density).toInt())
        dialog.show()
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        updateSearchDialogScrollHeight(dialog)
        refreshSearchHistory(dialog, token, focusInput = true)
        input.postDelayed({
            if (searchDialog === dialog && token == searchDialogToken && !hasTouchscreen) {
                // На сенсорном 800×454 клавиатура занимает почти весь экран;
                // при входе показываем историю, а клавиатура открывается по касанию поля.
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 120)
    }

    private fun closeSearchDialog() {
        val dialog = searchDialog
        searchDialog = null
        searchDialogInput = null
        searchDialogScroll = null
        searchDialogList = null
        searchDialogClear = null
        searchDialogToken++
        searchDialogListGeneration++
        currentSearchHistory = emptyList()
        searchDialogSubmitted = true
        if (dialog != null) runCatching { dialog.dismiss() }
    }

    private fun searchDialogSafeHeightPx(density: Float): Int {
        val activityRoot = findViewById<View>(R.id.root)
        val insets = ViewCompat.getRootWindowInsets(activityRoot)
        return if (insets != null && activityRoot.height > 0) {
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            (activityRoot.height - bars.top - bars.bottom).coerceAtLeast((120 * density).toInt())
        } else {
            (resources.displayMetrics.heightPixels - (56 * density).toInt())
                .coerceAtLeast((120 * density).toInt())
        }
    }

    private fun updateSearchDialogScrollHeight(dialog: Dialog) {
        if (searchDialog !== dialog) return
        val scroll = searchDialogScroll ?: return
        val density = resources.displayMetrics.density
        val safeHeight = searchDialogSafeHeightPx(density)
        val fixed = ((48 + 18 + 48 + 12) * density).toInt()
        val maxList = (safeHeight - fixed).coerceAtLeast((48 * density).toInt())
        val desired = if (currentSearchHistory.isEmpty()) {
            (48 * density).toInt()
        } else {
            (currentSearchHistory.size * 48 * density).toInt()
        }
        val params = scroll.layoutParams
        params.height = minOf(desired, maxList, (340 * density).toInt())
        scroll.layoutParams = params
    }

    private fun refreshSearchHistory(dialog: Dialog, token: Long, focusInput: Boolean = false) {
        if (searchDialog !== dialog || token != searchDialogToken) return
        val generation = ++searchDialogListGeneration
        if (!libraryReady) {
            currentSearchHistory = emptyList()
            renderSearchHistory(dialog, token, generation, emptyList(), unavailable = true, focusInput = focusInput)
            return
        }
        libraryExecutor.execute {
            val result = runCatching { libraryStore.listSearchHistory() }
            menuHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (searchDialog !== dialog || token != searchDialogToken ||
                    generation != searchDialogListGeneration
                ) {
                    return@post
                }
                val records = result.getOrNull()
                if (records == null) {
                    currentSearchHistory = emptyList()
                    renderSearchHistory(
                        dialog,
                        token,
                        generation,
                        emptyList(),
                        unavailable = true,
                        focusInput = focusInput,
                    )
                } else {
                    currentSearchHistory = records
                    renderSearchHistory(
                        dialog,
                        token,
                        generation,
                        records,
                        unavailable = false,
                        focusInput = focusInput,
                    )
                }
            }
        }
    }

    private fun renderSearchHistory(
        dialog: Dialog,
        token: Long,
        generation: Long,
        records: List<SearchQueryRecord>,
        unavailable: Boolean,
        focusInput: Boolean,
    ) {
        if (searchDialog !== dialog || token != searchDialogToken ||
            generation != searchDialogListGeneration
        ) {
            return
        }
        val density = resources.displayMetrics.density
        val list = searchDialogList ?: return
        val clear = searchDialogClear
        val input = searchDialogInput
        list.removeAllViews()
        clear?.isEnabled = records.isNotEmpty()
        clear?.visibility = if (records.isEmpty()) View.GONE else View.VISIBLE
        if (records.isEmpty()) {
            val hint = TextView(this).apply {
                text = getString(
                    if (unavailable) R.string.search_history_unavailable else R.string.search_history_empty,
                )
                textSize = 13f
                setTextColor(Color.parseColor("#B3FFFFFF"))
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
                minHeight = (48 * density).toInt()
            }
            list.addView(
                hint,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (48 * density).toInt()),
            )
        } else {
            for (record in records) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = (48 * density).toInt()
                }
                val main = TextView(this).apply {
                    text = record.query
                    textSize = 15f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER_VERTICAL
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding((12 * density).toInt(), 4, (8 * density).toInt(), 4)
                    isFocusable = true
                    isClickable = true
                    background = getDrawable(R.drawable.bg_library_item)
                    setOnClickListener {
                        if (searchDialog !== dialog || token != searchDialogToken) return@setOnClickListener
                        submitSearchFromDialog(record.query, dialog, token, searchDialogColdStart)
                    }
                }
                val delete = Button(this).apply {
                    text = getString(R.string.search_history_row_delete)
                    contentDescription = getString(R.string.search_history_delete_desc) + ": " + record.query
                    textSize = 12f
                    isAllCaps = false
                    minimumWidth = 0
                    minimumHeight = (48 * density).toInt()
                    setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
                    isFocusable = true
                    setOnClickListener {
                        if (searchDialog !== dialog || token != searchDialogToken) return@setOnClickListener
                        deleteSearchQueryFromDialog(dialog, token, record)
                    }
                }
                val mainParams = LinearLayout.LayoutParams(0, (48 * density).toInt(), 1f)
                row.addView(main, mainParams)
                val delParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (48 * density).toInt(),
                ).apply { marginStart = (4 * density).toInt() }
                row.addView(delete, delParams)
                list.addView(
                    row,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        }
        updateSearchDialogScrollHeight(dialog)
        if (focusInput) {
            input?.requestFocus()
        } else if (list.childCount > 0) {
            val focusable = list.getChildAt(0)
            if (focusable != null && !focusable.hasFocus()) {
                // При обновлении после удаления возвращаем фокус на поле ввода,
                // чтобы он не терялся на удалённой строке.
                if (input?.isFocused != true) input?.requestFocus()
            }
        }
    }

    private fun deleteSearchQueryFromDialog(dialog: Dialog, token: Long, record: SearchQueryRecord) {
        if (searchDialog !== dialog || token != searchDialogToken) return
        searchDialogListGeneration++
        runLibraryIoResult(
            work = { libraryStore.deleteSearchQuery(record.queryKey) },
            onSuccess = { deleted ->
                if (searchDialog !== dialog || token != searchDialogToken) return@runLibraryIoResult
                if (deleted) {
                    Toast.makeText(this, R.string.search_history_deleted, Toast.LENGTH_SHORT).show()
                }
                refreshSearchHistory(dialog, token)
            },
            onError = {
                if (searchDialog === dialog && token == searchDialogToken) {
                    Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
                    refreshSearchHistory(dialog, token)
                }
            },
        )
    }

    private fun confirmClearSearchHistory(dialog: Dialog, token: Long, coldStart: Boolean) {
        if (searchDialog !== dialog || token != searchDialogToken) return
        if (currentSearchHistory.isEmpty()) return
        showConfirmDialog(
            titleText = getString(R.string.search_history_clear_title),
            messageText = getString(R.string.search_history_clear_message),
            positiveLabel = getString(R.string.search_history_clear_confirm),
        ) {
            if (searchDialog !== dialog || token != searchDialogToken) return@showConfirmDialog
            searchDialogListGeneration++
            runLibraryIoResult(
                work = { libraryStore.clearSearchHistory() },
                onSuccess = {
                    if (searchDialog !== dialog || token != searchDialogToken) return@runLibraryIoResult
                    Toast.makeText(this, R.string.search_history_cleared, Toast.LENGTH_SHORT).show()
                    refreshSearchHistory(dialog, token, focusInput = true)
                },
                onError = {
                    if (searchDialog === dialog && token == searchDialogToken) {
                        Toast.makeText(this, R.string.library_error, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }

    private fun submitSearchFromDialog(raw: String, dialog: Dialog, token: Long, coldStart: Boolean) {
        if (searchDialog !== dialog || token != searchDialogToken) return
        val text = SearchHistoryRules.normalize(raw)
        if (text == null) {
            searchDialogInput?.error = getString(R.string.search_input_empty)
            searchDialogInput?.requestFocus()
            return
        }
        if (searchDialogSubmitted) return
        searchDialogSubmitted = true
        searchDialogToken++
        searchDialogListGeneration++
        searchDialog = null
        searchDialogInput = null
        searchDialogScroll = null
        searchDialogList = null
        searchDialogClear = null
        currentSearchHistory = emptyList()
        if (dialog.isShowing) dialog.dismiss()
        rememberSearchQuery(text)
        handleSearchSubmitted(text, coldStart)
    }

    private fun rememberSearchQuery(query: String) {
        if (!libraryReady) return
        libraryExecutor.execute {
            runCatching { libraryStore.saveSearchQuery(query) }
        }
    }

    private fun handleSearchSubmitted(query: String, coldStart: Boolean) {
        val text = SearchHistoryRules.normalize(query) ?: return
        pendingSearchQuery = text
        searchDeliveryAttempts = 0
        searchDeliveryActive = false
        if (coldStart || pageHadError || errorView.isVisible || webView.url.isNullOrBlank() ||
            webView.url.orEmpty().startsWith("about:")
        ) {
            loadHomeColdStart()
        } else {
            deliverPendingSearch()
        }
    }

    private fun submitSearch(query: String) {
        val text = SearchHistoryRules.normalize(query) ?: return
        pendingSearchQuery = text
        searchDeliveryAttempts = 0
        searchDeliveryActive = false
        if (webView.url.isNullOrBlank() || webView.url.orEmpty().startsWith("about:")) {
            loadHomeColdStart()
        } else {
            deliverPendingSearch()
        }
    }

    private fun deliverPendingSearch() {
        val query = pendingSearchQuery ?: return
        if (searchDeliveryActive) return
        searchDeliveryActive = true
        searchDeliveryAttempts++
        webView.evaluateJavascript(
            "(function(){try{return !!(window.__tvSearch && window.__tvSearch(${JSONObject.quote(query)}));}catch(e){return false;}})()",
        ) { result ->
            if (result?.contains("true") == true) {
                pendingSearchQuery = null
                searchDeliveryAttempts = 0
                searchDeliveryActive = false
            } else if (searchDeliveryAttempts < SEARCH_DELIVERY_MAX_ATTEMPTS) {
                menuHandler.postDelayed({
                    searchDeliveryActive = false
                    if (libraryScreen == LibraryScreen.NONE) deliverPendingSearch()
                }, SEARCH_DELIVERY_RETRY_MS)
            } else {
                searchDeliveryActive = false
                pendingSearchQuery = null
            }
        }
    }

    private fun handleBack() {
        if (libraryScreen != LibraryScreen.NONE) {
            handleLibraryBack()
            return
        }
        if (emptyView.isVisible) hideEmptyState()
        if (errorView.isVisible) {
            hideError()
            pageHadError = false
            pageErrorKind = null
            pageErrorHttpCode = null
        }
        val returnState = libraryReturnToState
        val openedPath = libraryOpenedCardPath
        if (returnState != null && openedPath != null) {
            val currentPath = currentPageUrl?.let {
                UrlPolicy.parseAllowedUrl(it, rules.allowedHosts)?.path?.let { p -> UrlPolicy.canonicalTitlePath(p) }
            }
            if (currentPath == openedPath) {
                libraryReturnToState = null
                libraryOpenedCardPath = null
                libraryOpenedCardUrl = null
                val historyIndex = webView.copyBackForwardList().currentIndex
                if (historyIndex > 0) {
                    webView.evaluateJavascript("history.back()", null)
                }
                openLibraryScreen(returnState.screen, returnState.fromColdStart, returnState)
                return
            }
        }
        // canGoBack() на некоторых WebView (эмулятор Android TV, Chrome 91)
        // возвращает false при непустой истории, поэтому смотрим индекс.
        val historyIndex = webView.copyBackForwardList().currentIndex
        when {
            isFullscreenActive() -> exitFullscreenInternal()
            // Нативный goBack() на некоторых WebView не срабатывает,
            // а history.back() в странице — срабатывает.
            historyIndex > 0 -> webView.evaluateJavascript("history.back()", null)
            !isStartPage() -> webView.loadUrl(currentOrigin() + "/")
            else -> confirmExit()
        }
    }

    private fun contentOrigins(): Set<String> =
        rules.allowedHosts.map { "https://$it" }.toSet()

    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: SecurityException) {
            // Без разрешения не скрываем ошибку сети: пробуем подключиться.
            true
        } catch (e: RuntimeException) {
            true
        }
    }

    private fun decodeJsString(raw: String?): String? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        return runCatching { JSONArray("[$raw]").getString(0) }.getOrNull()
            ?: raw.trim('"')
    }

    private fun verifyPageAfterLoad(url: String, token: Long, attempt: Int) {
        if (token != pageToken || pageHadError || isFinishing || isDestroyed) return
        if (url.startsWith("about:")) return
        webView.evaluateJavascript(
            "(window.__tvClassifyPage && window.__tvClassifyPage()) || null",
        ) { result ->
            if (token != pageToken || pageHadError || isFinishing || isDestroyed) return@evaluateJavascript
            val state = decodeJsString(result) ?: "ok"
            when (state) {
                "challenge_pending" -> {
                    if (attempt < CHALLENGE_VERIFY_MAX_ATTEMPTS) {
                        menuHandler.postDelayed({
                            if (token == pageToken && !pageHadError) {
                                verifyPageAfterLoad(url, token, attempt + 1)
                            }
                        }, CHALLENGE_VERIFY_DELAY_MS)
                    } else {
                        val safeTarget = url.takeIf {
                            it != ABOUT_BLANK && UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts)
                        }
                        onPageErrorClassified(PageErrorKind.BROWSER_CHECK, 200, safeTarget, url)
                    }
                }
                "search_loading", "catalog_loading" -> {
                    if (attempt < LOADING_VERIFY_MAX_ATTEMPTS) {
                        menuHandler.postDelayed({
                            if (token == pageToken && !pageHadError) {
                                verifyPageAfterLoad(url, token, attempt + 1)
                            }
                        }, LOADING_VERIFY_DELAY_MS)
                    } else {
                        val safeTarget = url.takeIf {
                            it != ABOUT_BLANK && UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts)
                        }
                        onPageErrorClassified(PageErrorKind.INCOMPLETE_LOAD, null, safeTarget, url)
                    }
                }
                "search_empty" -> {
                    markPageVerifiedOk(url, token)
                    if (token == pageToken && !pageHadError) showEmptyState(EMPTY_SEARCH, url)
                }
                "catalog_empty" -> {
                    markPageVerifiedOk(url, token)
                    if (token == pageToken && !pageHadError) showEmptyState(EMPTY_CATALOG, url)
                }
                else -> markPageVerifiedOk(url, token)
            }
        }
    }

    private fun verifyNotFoundAsEmpty(url: String, token: Long) {
        if (token != pageToken || isFinishing || isDestroyed) return
        webView.evaluateJavascript(
            "(window.__tvClassifyPage && window.__tvClassifyPage()) || null",
        ) { result ->
            if (token != pageToken || isFinishing || isDestroyed) return@evaluateJavascript
            val state = decodeJsString(result)
            if (state != "catalog_empty" && state != "search_empty") return@evaluateJavascript
            // Сайт отдаёт свою пустую страницу каталога/поиска с HTTP 404: это
            // пустая выдача с действующими фильтрами, а не сбой загрузки.
            pageHadError = false
            pageErrorKind = null
            pageErrorHttpCode = null
            failedTargetUrl = null
            lastErrorCode = 0
            hideError()
            mirrorManager.onSuccess(url)
            showEmptyState(if (state == "search_empty") EMPTY_SEARCH else EMPTY_CATALOG, url)
            updateDrawerLabels()
            updateBackButton()
        }
    }

    private fun markPageVerifiedOk(url: String, token: Long) {
        if (token != pageToken || pageHadError) return
        mirrorManager.onSuccess(url)
        maybeSaveLastRoute(url)
        failedTargetUrl = null
        lastErrorCode = 0
        pageErrorKind = null
        pageErrorHttpCode = null
        if (errorView.isVisible) hideError()
        maybeShowDensityClampNotice()
    }

    private fun maybeShowDensityClampNotice() {
        if (densityClampNoticeShown) return
        val context = PageErrorClassifier.contextFor(webView.url ?: currentPageUrl, rules.allowedHosts)
        if (context != PageContext.HOME && context != PageContext.CATALOG) return
        val requested = CatalogDensity.sanitize(settings.catalogColumns)
        if (requested == CatalogDensity.AS_SITE) return
        val widthDp = currentWidthDp()
        if (!CatalogDensity.isClamped(requested, widthDp)) return
        densityClampNoticeShown = true
        val effective = CatalogDensity.effectiveColumns(requested, widthDp)
        Toast.makeText(
            this,
            getString(R.string.settings_density_clamped, effective, requested),
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun showEmptyState(kind: String, url: String) {
        if (pageHadError) return
        emptyStateKind = kind
        emptyStateUrl = url
        val textView = findViewById<TextView>(R.id.empty_text)
        val primary = findViewById<Button>(R.id.empty_primary)
        if (kind == EMPTY_SEARCH) {
            val query = UrlPolicy.readSearchQuery(url, rules.allowedHosts)
            textView.text = if (!query.isNullOrEmpty()) {
                getString(R.string.empty_search_message, query)
            } else {
                getString(R.string.empty_search_message_generic)
            }
            primary.setText(R.string.empty_search_change)
        } else {
            val info = CatalogFilters.parse(url, rules.allowedHosts)
            val summary = info?.summary()
            textView.text = if (!summary.isNullOrEmpty()) {
                getString(R.string.empty_catalog_message, summary)
            } else {
                getString(R.string.empty_catalog_generic)
            }
            primary.setText(R.string.empty_catalog_reset)
        }
        errorView.visibility = View.GONE
        emptyView.visibility = View.VISIBLE
        updateBackButton()
        updateMenuButton()
        primary.requestFocus()
    }

    private fun hideEmptyState() {
        if (::emptyView.isInitialized) emptyView.visibility = View.GONE
        emptyStateKind = null
        emptyStateUrl = null
    }

    private fun handleEmptyPrimary() {
        val kind = emptyStateKind
        val url = emptyStateUrl ?: currentPageUrl ?: webView.url
        hideEmptyState()
        if (kind == EMPTY_SEARCH) {
            val query = UrlPolicy.readSearchQuery(url, rules.allowedHosts).orEmpty()
            showSearchDialog(coldStart = false, initialQuery = query)
        } else if (kind == EMPTY_CATALOG) {
            val origin = currentOrigin()
            val reset = CatalogFilters.resetUrl(url, origin, rules.allowedHosts)
                ?: mirrorManager.join(origin, "/")
            mirrorManager.cancelStartup()
            failedTargetUrl = reset
            webView.loadUrl(reset)
        }
    }

    private fun onWebError(code: Int, url: String) {
        val online = isNetworkAvailable()
        val kind = PageErrorClassifier.fromWebViewError(code, online)
        val safeTarget = url.takeIf {
            it != ABOUT_BLANK && UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts)
        }
        onPageErrorClassified(kind, null, safeTarget, url)
    }

    private fun onHttpStatusError(status: Int, url: String) {
        val kind = PageErrorClassifier.fromHttpStatus(status)
        val safeTarget = url.takeIf {
            it != ABOUT_BLANK && UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts)
        }
        onPageErrorClassified(kind, status, safeTarget, url)
    }

    private fun onPageError(code: Int, url: String) = onWebError(code, url)

    private fun onPageErrorClassified(
        kind: PageErrorKind,
        httpCode: Int?,
        safeTarget: String?,
        rawUrl: String,
    ) {
        if (BuildConfig.DEBUG) {
            Log.d("MainActivity", "onPageError kind=$kind code=${httpCode ?: 0} url=${rawUrl.substringBefore('?').substringBefore('#')}")
        }
        if (safeTarget != null) failedTargetUrl = safeTarget
        lastErrorCode = httpCode ?: kind.ordinal
        if (PageErrorClassifier.isRetryableForAutoSwitch(kind)) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastMirrorSwitchElapsed > MIRROR_SWITCH_DEBOUNCE_MS) {
                val target = safeTarget ?: rawUrl
                val next = mirrorManager.autoSwitch(target, isLoggedIn(target))
                if (next != null) {
                    lastMirrorSwitchElapsed = now
                    pageHadError = false
                    pageErrorKind = null
                    pageErrorHttpCode = null
                    failedTargetUrl = next
                    hideError()
                    hideEmptyState()
                    webView.loadUrl(next)
                    return
                }
            }
        }
        val context = PageErrorClassifier.contextFor(safeTarget ?: rawUrl, rules.allowedHosts)
        showPageError(kind, httpCode, context)
    }

    private fun showPageError(kind: PageErrorKind, httpCode: Int?, context: PageContext) {
        pageHadError = true
        pageErrorKind = kind
        pageErrorHttpCode = httpCode
        lastErrorCode = httpCode ?: kind.ordinal
        pageToken++
        currentCardMeta = null
        cardMetaToken++
        starButton.visibility = View.GONE
        cancelPendingResume(callJs = true)
        pendingStartOverPath = null
        hideEmptyState()
        errorView.visibility = View.VISIBLE
        updateBackButton()
        updateMenuButton()
        updateStarButton()
        findViewById<TextView>(R.id.error_text).text = formatPageError(kind, httpCode, context)
        findViewById<Button>(R.id.error_retry).requestFocus()
    }

    private fun formatPageError(kind: PageErrorKind, httpCode: Int?, context: PageContext): String {
        val kindText = when (kind) {
            PageErrorKind.OFFLINE -> getString(R.string.error_offline)
            PageErrorKind.DNS -> getString(R.string.error_dns)
            PageErrorKind.TLS -> getString(R.string.error_tls)
            PageErrorKind.TIMEOUT -> getString(R.string.error_timeout)
            PageErrorKind.CONNECT -> getString(R.string.error_connect)
            PageErrorKind.HTTP_403 -> getString(R.string.error_http_403)
            PageErrorKind.HTTP_404 -> getString(R.string.error_http_404)
            PageErrorKind.HTTP_5XX -> getString(R.string.error_http_5xx, httpCode ?: 500)
            PageErrorKind.HTTP_OTHER -> getString(R.string.error_http_other, httpCode ?: 0)
            PageErrorKind.BROWSER_CHECK -> getString(R.string.error_browser_check)
            PageErrorKind.INCOMPLETE_LOAD -> getString(R.string.error_incomplete_load)
            PageErrorKind.OTHER -> getString(R.string.error_other)
        }
        val contextRes = when (context) {
            PageContext.HOME -> R.string.error_ctx_home
            PageContext.SEARCH -> R.string.error_ctx_search
            PageContext.CATALOG -> R.string.error_ctx_catalog
            PageContext.TITLE -> R.string.error_ctx_title
            PageContext.OTHER -> R.string.error_ctx_other
        }
        return getString(contextRes, kindText)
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
        if (drawerOpen) closeDrawer()
        if (isFullscreenActive()) exitFullscreenInternal()
        closeMirrorDialog()
        val effective = failedTargetUrl?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }
            ?: currentUrl?.takeIf { UrlPolicy.isAllowedPageUrl(it, rules.allowedHosts) }
        val currentHost = effective?.let { Uri.parse(it).host }
        val token = ++mirrorDialogToken
        val density = resources.displayMetrics.density
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_mirrors)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setCancelable(true)
        val title = dialog.findViewById<TextView>(R.id.mirror_dialog_title)
        val check = dialog.findViewById<Button>(R.id.mirror_dialog_check)
        val close = dialog.findViewById<Button>(R.id.mirror_dialog_close)
        val scroll = dialog.findViewById<ScrollView>(R.id.mirror_dialog_scroll)
        val list = dialog.findViewById<LinearLayout>(R.id.mirror_dialog_list)
        title.text = getString(R.string.mirrors_title)
        mirrorDialog = dialog
        mirrorDialogCheck = check
        mirrorDialogScroll = scroll
        mirrorDialogList = list
        mirrorDialogActiveGeneration = token
        mirrorDialogChecking = false
        val specs = ArrayList<ProbeRequestSpec>()
        val rows = ArrayList<MirrorDialogRow>()
        for (origin in origins) {
            val host = Uri.parse(origin).host.orEmpty()
            val isCurrent = host.equals(currentHost, ignoreCase = true)
            val homeUrl = UrlPolicy.parseAllowedUrl(origin.trimEnd('/') + "/", rules.allowedHosts)?.raw
                ?: continue
            val targetUrl = effective?.let {
                UrlPolicy.safeMirrorRemap(it, origin, rules.allowedHosts)
            }?.takeIf { it != homeUrl }
            val homeIndex = specs.size
            specs.add(ProbeRequestSpec(origin = origin, url = homeUrl, isTarget = false))
            val targetIndex = if (targetUrl != null) {
                val index = specs.size
                specs.add(ProbeRequestSpec(origin = origin, url = targetUrl, isTarget = true))
                index
            } else {
                null
            }
            val rowView = TextView(this).apply {
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                minHeight = (48 * density).toInt()
                isFocusable = true
                isClickable = true
                background = getDrawable(R.drawable.bg_library_item)
                setOnClickListener {
                    if (mirrorDialog !== dialog || token != mirrorDialogToken) return@setOnClickListener
                    if (host.equals(currentHost, ignoreCase = true)) return@setOnClickListener
                    closeMirrorDialog()
                    if (isLoggedIn(effective ?: origin)) {
                        confirmMirrorSwitch(origin, effective)
                    } else {
                        loadMirror(origin, effective)
                    }
                }
            }
            val row = MirrorDialogRow(
                origin = origin,
                host = host,
                isCurrent = isCurrent,
                homeIndex = homeIndex,
                targetIndex = targetIndex,
                targetUrl = targetUrl,
                view = rowView,
            )
            rows.add(row)
            list.addView(
                rowView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = (4 * density).toInt() },
            )
        }
        mirrorDialogSpecs = specs
        mirrorDialogResults = arrayOfNulls(specs.size)
        mirrorDialogRows = rows
        fun renderAllRows() {
            if (mirrorDialog !== dialog || token != mirrorDialogToken) return
            for (row in rows) renderMirrorRow(row)
        }
        renderAllRows()
        val widthPx = minOf(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (560 * density).toInt(),
        ).coerceAtLeast((300 * density).toInt())
        val safeHeight = searchDialogSafeHeightPx(density)
        val fixed = ((22 + 30 + 48 + 12) * density).toInt()
        val maxListHeight = (safeHeight - fixed).coerceAtLeast((96 * density).toInt())
        val desiredListHeight = (rows.size * 68 * density).toInt().coerceAtLeast((96 * density).toInt())
        val scrollParams = scroll.layoutParams
        scrollParams.height = minOf(desiredListHeight, maxListHeight)
        scroll.layoutParams = scrollParams
        dialog.setOnDismissListener {
            if (mirrorDialog === dialog) {
                mirrorDialog = null
                mirrorDialogCheck = null
                mirrorDialogScroll = null
                mirrorDialogList = null
                mirrorDialogToken++
                mirrorProbeSession?.cancel()
                mirrorProbeSession = null
                mirrorDialogChecking = false
                mirrorDialogSpecs = emptyList()
                mirrorDialogResults = emptyArray()
                mirrorDialogRows = emptyList()
            }
        }
        close.setOnClickListener {
            if (mirrorDialog === dialog) dialog.dismiss()
        }
        check.setOnClickListener {
            if (mirrorDialog !== dialog || token != mirrorDialogToken) return@setOnClickListener
            startMirrorChecks(dialog, token, check)
        }
        dialog.show()
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        rows.firstOrNull()?.view?.let { firstView ->
            firstView.post { firstView.requestFocus() }
        }
    }

    private fun closeMirrorDialog() {
        val dialog = mirrorDialog
        mirrorDialog = null
        mirrorDialogCheck = null
        mirrorDialogScroll = null
        mirrorDialogList = null
        mirrorDialogToken++
        mirrorProbeSession?.cancel()
        mirrorProbeSession = null
        mirrorDialogChecking = false
        mirrorDialogSpecs = emptyList()
        mirrorDialogResults = emptyArray()
        mirrorDialogRows = emptyList()
        if (dialog != null) runCatching { dialog.dismiss() }
    }

    private fun renderMirrorRow(row: MirrorDialogRow) {
        val hostLine = if (row.isCurrent) {
            getString(R.string.mirror_current, row.host)
        } else {
            row.host
        }
        val homeLine = describeMirrorProbe(row.homeIndex)
        val sb = StringBuilder(hostLine)
        if (row.targetIndex != null) {
            sb.append('\n').append(getString(R.string.mirror_probe_home, homeLine))
            sb.append('\n').append(getString(R.string.mirror_probe_target, describeMirrorProbe(row.targetIndex)))
        } else {
            sb.append('\n').append(homeLine)
        }
        row.view.text = sb
    }

    private fun describeMirrorProbe(index: Int): String {
        val result = mirrorDialogResults.getOrNull(index)
        if (result == null) {
            return getString(
                if (mirrorDialogChecking) R.string.mirror_probe_checking
                else R.string.mirror_probe_not_checked,
            )
        }
        val parts = ArrayList<String>()
        parts.add(
            getString(
                when (result.status) {
                    MirrorProbeStatus.NOT_CHECKED -> R.string.mirror_probe_not_checked
                    MirrorProbeStatus.CHECKING -> R.string.mirror_probe_checking
                    MirrorProbeStatus.AVAILABLE -> R.string.mirror_probe_available
                    MirrorProbeStatus.UNAVAILABLE -> R.string.mirror_probe_unavailable
                    MirrorProbeStatus.BROWSER_CHECK -> R.string.mirror_probe_browser
                },
            ),
        )
        if (result.status == MirrorProbeStatus.BROWSER_CHECK) {
            when (result.reason) {
                MirrorProbeReason.CHALLENGE -> parts.add(getString(R.string.mirror_probe_challenge))
                MirrorProbeReason.UNCERTAIN -> parts.add(getString(R.string.mirror_probe_uncertain))
                else -> Unit
            }
        } else if (result.status == MirrorProbeStatus.UNAVAILABLE) {
            when (result.reason) {
                MirrorProbeReason.OFFLINE -> parts.add(getString(R.string.mirror_probe_offline))
                MirrorProbeReason.DNS -> parts.add(getString(R.string.mirror_probe_dns))
                MirrorProbeReason.TLS -> parts.add(getString(R.string.mirror_probe_tls))
                MirrorProbeReason.TIMEOUT -> parts.add(getString(R.string.mirror_probe_timeout))
                MirrorProbeReason.CONNECT -> parts.add(getString(R.string.mirror_probe_connect))
                MirrorProbeReason.REDIRECT_BLOCKED -> parts.add(getString(R.string.mirror_probe_redirect_blocked))
                MirrorProbeReason.TOO_MANY_REDIRECTS -> parts.add(getString(R.string.mirror_probe_too_many_redirects))
                MirrorProbeReason.INVALID_URL -> parts.add(getString(R.string.mirror_probe_invalid))
                MirrorProbeReason.CANCELLED -> parts.add(getString(R.string.mirror_probe_cancelled))
                MirrorProbeReason.OTHER -> parts.add(getString(R.string.mirror_probe_error))
                else -> Unit
            }
        }
        result.httpCode?.let { parts.add(getString(R.string.mirror_probe_http, it)) }
        parts.add(getString(R.string.mirror_probe_latency, result.latencyMs))
        val finalHost = result.finalHost
        if (!finalHost.isNullOrEmpty()) {
            if (!finalHost.equals(Uri.parse(result.origin).host, ignoreCase = true)) {
                parts.add(getString(R.string.mirror_probe_redirect_to, finalHost))
            } else {
                parts.add(finalHost)
            }
        }
        return parts.joinToString(" · ")
    }

    private fun startMirrorChecks(dialog: Dialog, token: Long, check: Button) {
        if (mirrorDialog !== dialog || token != mirrorDialogToken) return
        if (mirrorProbeSession != null) return
        val specs = mirrorDialogSpecs
        if (specs.isEmpty()) return
        mirrorDialogChecking = true
        for (i in mirrorDialogResults.indices) mirrorDialogResults[i] = null
        check.isEnabled = false
        check.text = getString(R.string.mirrors_checking)
        for (row in mirrorDialogRows) renderMirrorRow(row)
        val runner = MirrorProbeRunner(
            allowedHosts = rules.allowedHosts,
            transportFactory = { UrlConnectionProbeTransport() },
            online = { isNetworkAvailable() },
            connectTimeoutMs = MIRROR_PROBE_CONNECT_TIMEOUT_MS,
            readTimeoutMs = MIRROR_PROBE_READ_TIMEOUT_MS,
            perProbeBudgetMs = MIRROR_PROBE_BUDGET_MS,
            packageBudgetMs = MIRROR_PROBE_PACKAGE_BUDGET_MS,
            maxParallel = MIRROR_PROBE_MAX_PARALLEL,
        )
        val session = runner.start(
            specs = specs,
            onResult = { id, result ->
                menuHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (mirrorDialog !== dialog || token != mirrorDialogToken) return@post
                    if (id in mirrorDialogResults.indices) mirrorDialogResults[id] = result
                    val row = mirrorDialogRows.firstOrNull {
                        it.homeIndex == id || it.targetIndex == id
                    } ?: return@post
                    renderMirrorRow(row)
                }
            },
            onComplete = { finalResults ->
                menuHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (mirrorDialog !== dialog || token != mirrorDialogToken) return@post
                    mirrorProbeSession = null
                    mirrorDialogChecking = false
                    for (i in finalResults.indices) {
                        if (i in mirrorDialogResults.indices) mirrorDialogResults[i] = finalResults[i]
                    }
                    check.isEnabled = true
                    check.text = getString(R.string.mirrors_check)
                    for (row in mirrorDialogRows) renderMirrorRow(row)
                }
            },
        )
        mirrorProbeSession = session
    }

    private fun confirmMirrorSwitch(origin: String, currentUrl: String?) {
        AlertDialog.Builder(this)
            .setTitle(R.string.mirror_switch_title)
            .setMessage(R.string.mirror_switch_warning)
            .setPositiveButton(R.string.mirror_switch) { _, _ -> loadMirror(origin, currentUrl) }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun loadMirror(origin: String, currentUrl: String?) {
        mirrorManager.cancelStartup()
        hideError()
        hideEmptyState()
        val source = currentUrl?.takeIf {
            it != ABOUT_BLANK && mirrorManager.isAllowed(it)
        } ?: failedTargetUrl?.takeIf {
            it != ABOUT_BLANK && mirrorManager.isAllowed(it)
        } ?: webView.url?.takeIf {
            it != ABOUT_BLANK && mirrorManager.isAllowed(it)
        }
        val target = source?.let {
            UrlPolicy.safeMirrorRemap(it, origin, rules.allowedHosts)
        } ?: mirrorManager.join(origin, "/")
        failedTargetUrl = target
        webView.loadUrl(target)
    }

    private fun showAbout() {
        val host = Uri.parse(webView.url ?: rules.startUrl).host ?: rules.allowedHosts.first()
        val cachedAt = remoteRules.cachedAt()
        val cachedVersion = remoteRules.cachedVersion()
        val rulesSource = if (cachedAt > 0 && cachedVersion > 0) {
            val formatted = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                .format(Date(cachedAt))
            getString(R.string.about_rules_remote, cachedVersion, formatted)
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
        val raw = currentPageUrl ?: webView.url ?: return false
        val path = Uri.parse(raw).path ?: return false
        // Страница фильма/сериала, а не список каталога (/films/, жанры, /page/N/).
        return Regex("^/(films|series|cartoons|animation|documentaries)/(.*/)?\\d+-[^/]+\\.html$")
            .containsMatchIn(path)
    }

    /* ---------- Таймер сна (FR-18) и автопереход серий (FR-19) ---------- */

    private fun canonicalTitlePathOf(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val parsed = UrlPolicy.parseAllowedUrl(rawUrl, rules.allowedHosts) ?: return null
        return UrlPolicy.canonicalTitlePath(parsed.path)
    }

    private fun currentTitlePath(): String? =
        canonicalTitlePathOf(currentPageUrl) ?: canonicalTitlePathOf(webView.url)

    private fun initializeSleepTimerOnCreate() {
        if (!::sleepTimerBadge.isInitialized) return
        sleepTimerBadge.visibility = View.GONE
        val state = settings.sleepTimerState()
        if (state.active) {
            scheduleSleepTimerTick()
        }
        updateSleepTimerBadge(System.currentTimeMillis())
    }

    private fun scheduleSleepTimerTick() {
        if (sleepTimerTickScheduled || isFinishing || isDestroyed) return
        sleepTimerTickScheduled = true
        menuHandler.postDelayed(sleepTimerTickRunnable, SLEEP_TIMER_TICK_MS)
    }

    private fun onSleepTimerTick() {
        sleepTimerTickScheduled = false
        if (isFinishing || isDestroyed) return
        val now = System.currentTimeMillis()
        val state = settings.sleepTimerState()
        if (!state.active) {
            updateSleepTimerBadge(now)
            return
        }
        val path = currentTitlePath()
        if (path != null && state.path != null && path != state.path) {
            settings.clearSleepTimer()
            updateSleepTimerBadge(now)
            return
        }
        if (state.mode == SleepTimerRules.MODE_MINUTES &&
            SleepTimerRules.isExpired(state.mode, state.deadlineMs, now)
        ) {
            expireSleepTimer(state, now)
            return
        }
        updateSleepTimerBadge(now)
        scheduleSleepTimerTick()
    }

    private fun expireSleepTimer(state: SleepTimerRules.TimerState, now: Long) {
        if (!state.active) return
        cancelPendingPlayerWork("sleep_stop")
        settings.clearSleepTimer()
        menuHandler.removeCallbacks(sleepTimerTickRunnable)
        sleepTimerTickScheduled = false
        val key = currentPlaybackIdentityKey
            ?: AutoNextRules.endedKey(state.path, lastKnownSeason, lastKnownEpisode, lastKnownTranslator)
        lastSleepExpiredKey = key
        lastSleepExpiredAt = now
        sleepStopPendingPath = state.path
        updateSleepTimerBadge(now)
        applySleepStopToPage()
        Toast.makeText(this, R.string.sleep_timer_expired, Toast.LENGTH_LONG).show()
    }

    private fun applySleepStopToPage() {
        if (!::webView.isInitialized) return
        webView.evaluateJavascript(
            "(window.__tvSleepStop && window.__tvSleepStop()) || '0'",
            null,
        )
    }

    private fun applySleepStopOnResumeIfNeeded() {
        val pendingPath = sleepStopPendingPath ?: return
        val path = currentTitlePath()
        if (path != null && path != pendingPath) {
            sleepStopPendingPath = null
            return
        }
        applySleepStopToPage()
        for (i in 1..SLEEP_TIMER_RESUME_RETRY_COUNT) {
            menuHandler.postDelayed({
                if (sleepStopPendingPath == pendingPath && !isFinishing && !isDestroyed) {
                    applySleepStopToPage()
                }
            }, i * SLEEP_TIMER_RESUME_REAPPLY_MS)
        }
    }

    private fun clearSleepStopPendingByUser() {
        sleepStopPendingPath = null
        lastSleepExpiredKey = null
        lastSleepExpiredAt = 0L
        if (!autoNextInFlight) {
            handledEndedKey = null
            endedProcessingKey = null
        }
        if (::webView.isInitialized) {
            webView.evaluateJavascript(
                "window.__tvClearSleepStop && window.__tvClearSleepStop();",
                null,
            )
        }
    }

    private fun reconcileSleepTimerOnResume() {
        val now = System.currentTimeMillis()
        val path = currentTitlePath()
        if (path != null) {
            reconcileSleepTimerWithPage(
                currentPageUrl ?: webView.url,
                clearMismatch = true,
                pageReady = currentPageUrl != null,
            )
        } else {
            val state = settings.sleepTimerState()
            if (state.active) {
                if (state.mode == SleepTimerRules.MODE_MINUTES &&
                    SleepTimerRules.isExpired(state.mode, state.deadlineMs, now)
                ) {
                    expireSleepTimer(state, now)
                } else {
                    scheduleSleepTimerTick()
                    updateSleepTimerBadge(now)
                }
            } else {
                updateSleepTimerBadge(now)
            }
        }
        if (sleepStopPendingPath != null) {
            val pendingPath = sleepStopPendingPath
            if (path == null || path == pendingPath) applySleepStopOnResumeIfNeeded()
        }
    }

    private fun reconcileSleepTimerWithPage(
        url: String?,
        clearMismatch: Boolean,
        pageReady: Boolean,
    ) {
        val now = System.currentTimeMillis()
        val path = canonicalTitlePathOf(url)
        val state = settings.sleepTimerState()
        if (!state.active) {
            updateSleepTimerBadge(now)
            if (pageReady && sleepStopPendingPath != null && sleepStopPendingPath == path) {
                applySleepStopOnResumeIfNeeded()
            }
            return
        }
        if (clearMismatch && (path == null || path != state.path)) {
            settings.clearSleepTimer()
            menuHandler.removeCallbacks(sleepTimerTickRunnable)
            sleepTimerTickScheduled = false
            updateSleepTimerBadge(now)
            return
        }
        if (state.mode == SleepTimerRules.MODE_MINUTES &&
            SleepTimerRules.isExpired(state.mode, state.deadlineMs, now)
        ) {
            expireSleepTimer(state, now)
            return
        }
        scheduleSleepTimerTick()
        updateSleepTimerBadge(now)
    }

    private fun onMainPageStarted(url: String) {
        preferenceRunSeq++
        discardPendingPlayerActions()
        cancelAutoNextInFlight()
        handledEndedKey = null
        endedProcessingKey = null
        currentPlaybackIdentityKey = null
        lastKnownSeason = ""
        lastKnownEpisode = ""
        lastKnownTranslator = ""
        val path = canonicalTitlePathOf(url)
        val state = settings.sleepTimerState()
        if (state.active) {
            if (path == null || path != state.path) {
                settings.clearSleepTimer()
                menuHandler.removeCallbacks(sleepTimerTickRunnable)
                sleepTimerTickScheduled = false
                lastSleepExpiredKey = null
                lastSleepExpiredAt = 0L
                sleepStopPendingPath = null
                updateSleepTimerBadge(System.currentTimeMillis())
            } else {
                scheduleSleepTimerTick()
                updateSleepTimerBadge(System.currentTimeMillis())
            }
        } else {
            updateSleepTimerBadge(System.currentTimeMillis())
        }
        val pending = sleepStopPendingPath
        if (pending != null && path != pending) sleepStopPendingPath = null
    }

    private fun sleepTimerModeLabel(state: SleepTimerRules.TimerState): String =
        when (state.mode) {
            SleepTimerRules.MODE_MINUTES -> getString(R.string.sleep_timer_minutes, state.minutes)
            SleepTimerRules.MODE_END -> getString(R.string.sleep_timer_end)
            else -> getString(R.string.sleep_timer_off)
        }

    private fun sleepTimerFullLabel(state: SleepTimerRules.TimerState, now: Long): String {
        if (state.mode == SleepTimerRules.MODE_MINUTES) {
            val remaining = SleepTimerRules.remainingSeconds(state.deadlineMs, now)
            if (remaining > 0L) {
                return getString(
                    R.string.sleep_timer_minutes_remaining,
                    state.minutes,
                    SleepTimerRules.formatRemaining(remaining),
                )
            }
            return getString(R.string.sleep_timer_minutes, state.minutes)
        }
        return sleepTimerModeLabel(state)
    }

    private fun updateSleepTimerBadge(now: Long = System.currentTimeMillis()) {
        if (!::sleepTimerBadge.isInitialized) return
        val state = settings.sleepTimerState()
        if (!state.active) {
            sleepTimerBadge.visibility = View.GONE
            return
        }
        val text: String
        val description: String
        when (state.mode) {
            SleepTimerRules.MODE_MINUTES -> {
                val remaining = SleepTimerRules.formatRemaining(
                    SleepTimerRules.remainingSeconds(state.deadlineMs, now),
                )
                text = getString(R.string.sleep_timer_badge_minutes, state.minutes, remaining)
                description = getString(
                    R.string.sleep_timer_minutes_remaining,
                    state.minutes,
                    remaining,
                )
            }
            SleepTimerRules.MODE_END -> {
                text = getString(R.string.sleep_timer_badge_end)
                description = getString(R.string.sleep_timer_end)
            }
            else -> {
                sleepTimerBadge.visibility = View.GONE
                return
            }
        }
        sleepTimerBadge.text = text
        sleepTimerBadge.contentDescription = getString(R.string.sleep_timer_badge_desc, description)
        sleepTimerBadge.visibility = View.VISIBLE
    }

    private fun showSleepTimerDialog() {
        val state = settings.sleepTimerState()
        val labels = ArrayList<String>()
        labels.add(getString(R.string.sleep_timer_preset_off))
        for (minutes in SleepTimerRules.PRESET_MINUTES) {
            labels.add(getString(R.string.sleep_timer_preset_minutes, minutes))
        }
        labels.add(getString(R.string.sleep_timer_preset_end))
        val initial = when (state.mode) {
            SleepTimerRules.MODE_MINUTES -> SleepTimerRules.PRESET_MINUTES.indexOf(state.minutes) + 1
            SleepTimerRules.MODE_END -> labels.lastIndex
            else -> 0
        }.coerceAtLeast(0)
        pausePlaybackForDialog()
        showActionListDialog(
            title = getString(R.string.sleep_timer_title),
            labels = labels,
            initialFocusIndex = initial,
            onDismiss = { releasePlayerDialog() },
        ) { which ->
            val now = System.currentTimeMillis()
            val path = currentTitlePath()
            if (which == 0) {
                settings.clearSleepTimer()
                menuHandler.removeCallbacks(sleepTimerTickRunnable)
                sleepTimerTickScheduled = false
                clearSleepStopPendingByUser()
                updateSleepTimerBadge(now)
                Toast.makeText(
                    this,
                    getString(R.string.sleep_timer_set, getString(R.string.sleep_timer_off)),
                    Toast.LENGTH_SHORT,
                ).show()
            } else if (which == labels.lastIndex) {
                if (path != null && settings.setSleepTimerEnd(path)) {
                    clearSleepStopPendingByUser()
                    scheduleSleepTimerTick()
                    updateSleepTimerBadge(now)
                    Toast.makeText(
                        this,
                        getString(R.string.sleep_timer_set, getString(R.string.sleep_timer_end)),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } else {
                val minutes = SleepTimerRules.PRESET_MINUTES.getOrNull(which - 1)
                if (minutes != null && path != null &&
                    settings.setSleepTimerMinutes(minutes, now, path)
                ) {
                    clearSleepStopPendingByUser()
                    scheduleSleepTimerTick()
                    updateSleepTimerBadge(now)
                    Toast.makeText(
                        this,
                        getString(
                            R.string.sleep_timer_set,
                            getString(R.string.sleep_timer_minutes, minutes),
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private var lastKnownSeason: String = ""
    private var lastKnownEpisode: String = ""
    private var lastKnownTranslator: String = ""

    private fun updatePlaybackIdentity(json: JSONObject, pathOverride: String? = null) {
        val path = pathOverride ?: canonicalTitlePathOf(json.optString("url", "")) ?: return
        val currentPath = currentTitlePath() ?: return
        if (path != currentPath) return
        val season = json.optString("season", "").trim()
        val episode = json.optString("episode", "").trim()
        val translator = json.optString("translator", "").trim()
        if (season.isNotEmpty() || episode.isNotEmpty()) {
            lastKnownSeason = season
            lastKnownEpisode = episode
            lastKnownTranslator = translator
        }
        val key = AutoNextRules.endedKey(path, season, episode, translator) ?: return
        if (key != currentPlaybackIdentityKey) {
            val previous = currentPlaybackIdentityKey
            currentPlaybackIdentityKey = key
            if (!autoNextInFlight) {
                if (endedProcessingKey != null && endedProcessingKey != key) {
                    endedProcessingKey = null
                }
                if (handledEndedKey != null && handledEndedKey != key && previous != null) {
                    handledEndedKey = null
                }
            }
        }
    }

    private fun parseNextTargetFromJson(obj: JSONObject?): AutoNextTarget? {
        if (obj == null) return null
        return AutoNextRules.parseTarget(
            obj.optString("season", ""),
            obj.optString("episode", ""),
            obj.optString("kind", ""),
            obj.optString("label", ""),
        )
    }

    private fun cancelAutoNextInFlight() {
        autoNextTimeoutRunnable?.let { menuHandler.removeCallbacks(it) }
        autoNextTimeoutRunnable = null
        autoNextInFlight = false
        autoNextActiveRequestId = 0L
        autoNextActiveKey = null
    }

    private fun finishEndedProcessing(key: String) {
        if (endedProcessingKey == key) endedProcessingKey = null
    }

    private fun requestEpisodeTransitionFromNative(
        mode: String,
        target: AutoNextTarget? = null,
        autoplay: Boolean = true,
    ) {
        preferenceRunSeq++
        discardPendingPlayerActions()
        if (!isTitlePage()) {
            if (mode == "auto") {
                finishAutoNextFailure(reason = "no_episode")
            } else {
                Toast.makeText(this, R.string.auto_next_no_episode, Toast.LENGTH_SHORT).show()
            }
            return
        }
        val requestId = ++autoNextRequestSeq
        val params = JSONObject()
            .put("requestId", requestId.toString())
            .put("mode", mode)
            .put("autoplay", autoplay)
        if (target != null) {
            params.put("season", target.season)
            params.put("episode", target.episode)
            params.put("kind", if (target.kind == AutoNextTargetKind.NEXT_SEASON) "season" else "episode")
        }
        if (mode == "auto") {
            autoNextActiveRequestId = requestId
            autoNextTimeoutRunnable?.let { menuHandler.removeCallbacks(it) }
            val timeout = Runnable {
                if (autoNextInFlight && autoNextActiveRequestId == requestId) {
                    finishAutoNextFailure(reason = "timeout")
                }
            }
            autoNextTimeoutRunnable = timeout
            menuHandler.postDelayed(timeout, AUTO_NEXT_NATIVE_TIMEOUT_MS)
        }
        val js = "(function(){try{return !!(window.__tvRequestEpisodeTransition && " +
            "window.__tvRequestEpisodeTransition(${params}));}catch(e){return false;}})()"
        webView.evaluateJavascript(js) { result ->
            if (result?.contains("true") != true) {
                if (mode == "auto") {
                    finishAutoNextFailure(reason = "no_episode")
                } else {
                    Toast.makeText(this, R.string.auto_next_no_episode, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showAutoNextFailure(reason: String) {
        when (reason) {
            "sleep_stop", "cancelled" -> {
                if (reason == "cancelled") {
                    Toast.makeText(this, R.string.auto_next_cancelled, Toast.LENGTH_SHORT).show()
                }
            }
            "translator_changed", "translator_unavailable" ->
                Toast.makeText(this, R.string.auto_next_translator_unavailable, Toast.LENGTH_LONG).show()
            "no_target", "no_episode" ->
                Toast.makeText(this, R.string.auto_next_no_episode, Toast.LENGTH_SHORT).show()
            "busy" ->
                Toast.makeText(this, R.string.auto_next_busy, Toast.LENGTH_SHORT).show()
            else ->
                Toast.makeText(this, R.string.auto_next_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun finishAutoNextFailure(reason: String) {
        val key = autoNextActiveKey
        if (key != null) handledEndedKey = key
        cancelAutoNextInFlight()
        finishEndedProcessing(key.orEmpty())
        showAutoNextFailure(reason)
    }

    private fun timerStopsAtEnded(
        timerSnapshot: SleepTimerRules.TimerState,
        path: String,
        nowAtEnd: Long,
        json: JSONObject,
        endedKey: String,
    ): Boolean = timerSnapshot.active && (
        SleepTimerRules.shouldStopOnEnded(timerSnapshot.mode, timerSnapshot.deadlineMs, nowAtEnd) ||
            (timerSnapshot.path != null && timerSnapshot.path != path)
        ) || json.optBoolean("sleepStopped", false) ||
        (lastSleepExpiredKey != null && lastSleepExpiredKey == endedKey) ||
        (lastSleepExpiredAt > 0L && nowAtEnd - lastSleepExpiredAt in 0..15_000L &&
            sleepStopPendingPath == path)

    private fun onMainEndedMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        if (pageHadError || (::errorView.isInitialized && errorView.isVisible)) return
        val rawUrl = json.optString("url", "")
        val path = canonicalTitlePathOf(rawUrl) ?: return
        val currentPath = currentTitlePath() ?: return
        if (path != currentPath) return
        if (!isTitlePage()) return
        if (!json.optBoolean("ended", false)) return
        if (!json.optBoolean("mainVideo", false)) return
        val kind = UrlPolicy.kindFromPath(path) ?: return
        val season = json.optString("season", "").trim()
        val episode = json.optString("episode", "").trim()
        val translator = json.optString("translator", "").trim()
        val episodic = AutoNextRules.isEpisodicEnded(
            kind, season, episode, json.optBoolean("episodic", true),
        )
        if (!episodic) {
            // Полнометражный/неэпизодический контент (films, а также cartoons/
            // animation/documentaries без подтверждённой активной серии):
            // таймер «До конца» должен сработать, автопереход не выполняется.
            val endedKey = AutoNextRules.nonEpisodicEndedKey(path, translator) ?: return
            if (autoNextInFlight || endedKey == handledEndedKey || endedKey == endedProcessingKey) return
            endedProcessingKey = endedKey
            val timerSnapshot = settings.sleepTimerState()
            val nowAtEnd = System.currentTimeMillis()
            val timerStopAtReceipt = timerStopsAtEnded(timerSnapshot, path, nowAtEnd, json, endedKey)
            val payload = JSONObject(json.toString())
            completeMainEnded(
                endedKey = endedKey,
                identityKey = null,
                pageTokenSnapshot = pageToken,
                path = path,
                timerStopAtReceipt = timerStopAtReceipt,
                timerSnapshot = timerSnapshot,
                payload = payload,
                nextTarget = null,
                saveFailed = false,
            )
            return
        }
        updatePlaybackIdentity(json, path)
        val endedKey = AutoNextRules.endedKey(path, season, episode, translator) ?: return
        if (autoNextInFlight || endedKey == handledEndedKey || endedKey == endedProcessingKey) return
        endedProcessingKey = endedKey
        val timerSnapshot = settings.sleepTimerState()
        val nowAtEnd = System.currentTimeMillis()
        val timerStopAtReceipt = timerStopsAtEnded(timerSnapshot, path, nowAtEnd, json, endedKey)
        val pageTokenSnapshot = pageToken
        val metaSnapshot = currentCardMeta
        val hosts = rules.allowedHosts
        val resumeEnabledSnapshot = settings.resumeEnabled
        val payload = JSONObject(json.toString())
        if (!libraryReady) {
            completeMainEnded(
                endedKey = endedKey,
                identityKey = endedKey,
                pageTokenSnapshot = pageTokenSnapshot,
                path = path,
                timerStopAtReceipt = timerStopAtReceipt,
                timerSnapshot = timerSnapshot,
                payload = payload,
                nextTarget = parseNextTargetFromJson(payload.optJSONObject("next")),
                saveFailed = resumeEnabledSnapshot,
            )
            return
        }
        try {
            libraryExecutor.execute {
                var saveRecord: HistoryRecord? = null
                var saveError: Throwable? = null
                if (resumeEnabledSnapshot) {
                    val result = runCatching {
                        playbackTracker.onProgress(payload, hosts, metaSnapshot, System.currentTimeMillis())
                    }
                    saveRecord = result.getOrNull()
                    saveError = result.exceptionOrNull()
                }
                menuHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (pageTokenSnapshot != pageToken ||
                        currentTitlePath() != path ||
                        pageHadError ||
                        endedProcessingKey != endedKey ||
                        currentPlaybackIdentityKey != endedKey
                    ) {
                        finishEndedProcessing(endedKey)
                        return@post
                    }
                    val confirmed = !resumeEnabledSnapshot || (
                        saveError == null &&
                            AutoNextRules.isConfirmedFinishedRecord(
                                saveRecord, kind, path, season, episode,
                            )
                        )
                    if (resumeEnabledSnapshot && !confirmed) {
                        if (saveError != null) {
                            if (!libraryDbErrorShown) {
                                libraryDbErrorShown = true
                                Toast.makeText(
                                    this,
                                    getString(R.string.library_db_error, saveError?.message ?: ""),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        } else {
                            Toast.makeText(
                                this,
                                R.string.auto_next_save_failed,
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                    completeMainEnded(
                        endedKey = endedKey,
                        identityKey = endedKey,
                        pageTokenSnapshot = pageTokenSnapshot,
                        path = path,
                        timerStopAtReceipt = timerStopAtReceipt,
                        timerSnapshot = timerSnapshot,
                        payload = payload,
                        nextTarget = parseNextTargetFromJson(payload.optJSONObject("next")),
                        saveFailed = resumeEnabledSnapshot && !confirmed,
                    )
                }
            }
        } catch (e: RuntimeException) {
            completeMainEnded(
                endedKey = endedKey,
                identityKey = endedKey,
                pageTokenSnapshot = pageTokenSnapshot,
                path = path,
                timerStopAtReceipt = timerStopAtReceipt,
                timerSnapshot = timerSnapshot,
                payload = payload,
                nextTarget = parseNextTargetFromJson(payload.optJSONObject("next")),
                saveFailed = resumeEnabledSnapshot,
            )
        }
    }

    private fun completeMainEnded(
        endedKey: String,
        identityKey: String?,
        pageTokenSnapshot: Long,
        path: String,
        timerStopAtReceipt: Boolean,
        timerSnapshot: SleepTimerRules.TimerState,
        payload: JSONObject,
        nextTarget: AutoNextTarget?,
        saveFailed: Boolean,
    ) {
        if (isFinishing || isDestroyed || pageTokenSnapshot != pageToken ||
            pageHadError || currentTitlePath() != path ||
            endedProcessingKey != endedKey ||
            (identityKey != null && currentPlaybackIdentityKey != identityKey)
        ) {
            finishEndedProcessing(endedKey)
            return
        }
        val now = System.currentTimeMillis()
        val currentState = settings.sleepTimerState()
        val timerStop = timerStopAtReceipt ||
            (currentState.active && currentState.path == path &&
                SleepTimerRules.shouldStopOnEnded(currentState.mode, currentState.deadlineMs, now)) ||
            payload.optBoolean("sleepStopped", false) ||
            (lastSleepExpiredKey != null && lastSleepExpiredKey == endedKey) ||
            (lastSleepExpiredAt > 0L && now - lastSleepExpiredAt in 0..15_000L &&
                sleepStopPendingPath == path)
        val action = AutoNextRules.decide(
            timerStop = timerStop,
            saveFailed = saveFailed,
            alreadyHandled = handledEndedKey == endedKey,
            inFlight = autoNextInFlight,
            autoNextEpisode = settings.autoNextEpisode,
            autoNextSeason = settings.autoNextSeason,
            target = nextTarget,
        )
        when (action) {
            AutoNextAction.NEXT_EPISODE, AutoNextAction.NEXT_SEASON -> {
                handledEndedKey = endedKey
                endedProcessingKey = null
                autoNextInFlight = true
                autoNextActiveKey = endedKey
                requestEpisodeTransitionFromNative("auto", target = nextTarget, autoplay = true)
            }
            AutoNextAction.STOP_TIMER -> {
                handledEndedKey = endedKey
                cancelPendingPlayerWork("sleep_stop")
                val endMode = timerSnapshot.mode == SleepTimerRules.MODE_END ||
                    currentState.mode == SleepTimerRules.MODE_END
                if (currentState.active && currentState.path == path) {
                    settings.clearSleepTimer()
                    menuHandler.removeCallbacks(sleepTimerTickRunnable)
                    sleepTimerTickScheduled = false
                    updateSleepTimerBadge(now)
                }
                val alreadyExpiredRecently = lastSleepExpiredAt > 0L &&
                    now - lastSleepExpiredAt in 0..3_000L &&
                    sleepStopPendingPath == path
                if (endMode) {
                    Toast.makeText(this, R.string.sleep_timer_end_stopped, Toast.LENGTH_LONG).show()
                    webView.evaluateJavascript(
                        "window.__tvCancelSiteNext && window.__tvCancelSiteNext();",
                        null,
                    )
                } else {
                    if (!alreadyExpiredRecently) {
                        lastSleepExpiredKey = endedKey
                        lastSleepExpiredAt = now
                        sleepStopPendingPath = path
                        applySleepStopToPage()
                        Toast.makeText(this, R.string.sleep_timer_expired, Toast.LENGTH_LONG).show()
                    }
                }
                finishEndedProcessing(endedKey)
            }
            AutoNextAction.STOP_SAVE_FAILED,
            AutoNextAction.STOP_DISABLED,
            AutoNextAction.STOP_NO_NEXT,
            AutoNextAction.STOP_ALREADY_HANDLED,
            AutoNextAction.STOP_BUSY,
            -> {
                handledEndedKey = endedKey
                finishEndedProcessing(endedKey)
            }
        }
    }

    private fun onEpisodeTransitionMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        val ok = json.optBoolean("ok", false)
        val reason = json.optString("reason", "")
        val requestId = json.optString("requestId", "")
        val isAuto = autoNextInFlight && requestId == autoNextActiveRequestId.toString()
        val to = json.optJSONObject("to")
        if (ok) {
            val path = currentTitlePath()
            if (to != null && path != null) updatePlaybackIdentity(to, path)
            if (isAuto) {
                val key = autoNextActiveKey
                if (key != null) handledEndedKey = key
                cancelAutoNextInFlight()
                finishEndedProcessing(key.orEmpty())
            }
            refreshLatestResumable()
            schedulePlaybackPreferencesForPage(450L)
        } else {
            if (isAuto) {
                finishAutoNextFailure(reason)
            } else {
                showAutoNextFailure(reason)
            }
        }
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
            val qualities = info.optJSONArray("qualities") ?: JSONArray()
            var activeTranslator = "—"
            for (i in 0 until translators.length()) {
                val item = translators.optJSONObject(i) ?: continue
                if (item.optBoolean("active", false)) {
                    activeTranslator = TranslatorRules.readableLabel(item.optString("label"))
                    break
                }
            }
            val quality = info.optString("quality").ifBlank { "—" }
            val volume = info.optInt("volume", 0)
            val position = info.optInt("position", 0)
            val duration = info.optInt("duration", 0)

            val labels = ArrayList<String>()
            val actions = ArrayList<Int>()
            labels.add(
                getString(
                    R.string.player_seek,
                    formatTime(position),
                    if (duration > 0) formatTime(duration) else "—",
                ),
            )
            actions.add(0)
            labels.add(getString(R.string.player_translator, activeTranslator))
            actions.add(1)
            labels.add(getString(R.string.player_quality, quality))
            actions.add(2)
            labels.add(getString(R.string.player_volume, volume))
            actions.add(3)
            labels.add(getString(R.string.player_subtitles_title))
            actions.add(4)
            val nextEpisode = info.optJSONObject("nextEpisode")
            if (nextEpisode != null) {
                val nextLabel = nextEpisode.optString("label").trim()
                labels.add(
                    if (nextLabel.isNotEmpty()) {
                        getString(R.string.player_next_episode_label, nextLabel)
                    } else {
                        getString(R.string.player_next_episode)
                    },
                )
                actions.add(5)
            }
            val prevEpisode = info.optJSONObject("prevEpisode")
            if (prevEpisode != null) {
                val prevLabel = prevEpisode.optString("label").trim()
                labels.add(
                    if (prevLabel.isNotEmpty()) {
                        getString(R.string.player_prev_episode_label, prevLabel)
                    } else {
                        getString(R.string.player_prev_episode)
                    },
                )
                actions.add(6)
            }
            val timerState = settings.sleepTimerState()
            labels.add(
                getString(
                    R.string.player_sleep_timer,
                    sleepTimerFullLabel(timerState, System.currentTimeMillis()),
                ),
            )
            actions.add(7)
            labels.add(getString(R.string.player_fullscreen))
            actions.add(8)
            showActionListDialog(
                title = getString(R.string.player_title),
                labels = labels,
                onDismiss = { releasePlayerDialog() },
            ) { which ->
                when (actions.getOrNull(which)) {
                    0 -> showSeekDialog(position, duration)
                    1 -> showTranslatorDialog(translators)
                    2 -> showQualityDialog(qualities, quality)
                    3 -> showVolumeDialog(volume)
                    4 -> showSubtitlesDialog()
                    5 -> webView.post {
                        requestEpisodeTransitionFromNative("next", autoplay = true)
                    }
                    6 -> webView.post {
                        requestEpisodeTransitionFromNative("prev", autoplay = true)
                    }
                    7 -> showSleepTimerDialog()
                    8 -> toggleFullscreenFromPage()
                }
            }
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
            .setPositiveButton(R.string.action_ok, null)
            .setNegativeButton(R.string.action_cancel, null)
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

    private fun qualityPreferenceLabel(pref: String): String =
        when (QualityRules.sanitizePreference(pref)) {
            QualityRules.PREF_BEST -> getString(R.string.quality_pref_best)
            QualityRules.PREF_AUTO -> getString(R.string.quality_pref_auto)
            else -> "${QualityRules.sanitizePreference(pref)}p"
        }

    private fun subtitleBackgroundLabel(mode: String): String =
        when (SubtitleStyleRules.sanitizeBackground(mode)) {
            "dark" -> getString(R.string.subtitle_bg_dark)
            "light" -> getString(R.string.subtitle_bg_light)
            "none" -> getString(R.string.subtitle_bg_none)
            else -> getString(R.string.subtitle_bg_site)
        }

    private fun subtitleLanguageLabel(language: String): String =
        when (SubtitleRules.sanitizeLanguage(language)) {
            "ru" -> getString(R.string.subtitle_lang_ru)
            "uk" -> getString(R.string.subtitle_lang_uk)
            "en" -> getString(R.string.subtitle_lang_en)
            else -> getString(R.string.subtitle_lang_off)
        }

    private fun showQualityPreferenceDialog() {
        val values = ArrayList<String>()
        val labels = ArrayList<String>()
        values.add(QualityRules.PREF_AUTO)
        labels.add(getString(R.string.quality_pref_auto))
        values.add(QualityRules.PREF_BEST)
        labels.add(getString(R.string.quality_pref_best))
        for (level in QualityRules.CONFIRMED_LEVELS.sortedDescending()) {
            values.add(level.toString())
            labels.add("${level}p")
        }
        val initial = values.indexOf(settings.qualityPreference).coerceAtLeast(0)
        showActionListDialog(
            title = getString(R.string.player_quality_title),
            labels = labels,
            initialFocusIndex = initial,
        ) { which ->
            val chosen = values.getOrNull(which) ?: return@showActionListDialog
            settings.qualityPreference = chosen
            updateSettingsRows()
            if (isTitlePage() && chosen != QualityRules.PREF_AUTO) {
                scheduleCurrentPagePreferences(
                    includeTranslator = false,
                    includeQuality = true,
                    includeSubtitles = false,
                )
            }
        }
    }

    private fun showSubtitleLanguageDialog() {
        val values = SubtitleRules.LANGUAGES
        val labels = values.map { subtitleLanguageLabel(it) }
        val initial = values.indexOf(settings.subtitleDefaultLanguage).coerceAtLeast(0)
        showActionListDialog(
            title = getString(R.string.settings_subtitle_language_title),
            labels = labels,
            initialFocusIndex = initial,
        ) { which ->
            val chosen = values.getOrNull(which) ?: return@showActionListDialog
            settings.subtitleDefaultLanguage = chosen
            updateSettingsRows()
            if (isTitlePage() && settings.subtitleAutoApply) {
                scheduleCurrentPagePreferences(
                    includeTranslator = false,
                    includeQuality = false,
                    includeSubtitles = true,
                )
            }
        }
    }

    private fun captureDialogPlayback(callback: (Boolean) -> Unit) {
        if (!::webView.isInitialized) {
            callback(false)
            return
        }
        webView.evaluateJavascript(
            "(function(){try{return !!(window.__tvTakeDialogPlayback && window.__tvTakeDialogPlayback());}catch(e){return false;}})()",
        ) { result ->
            callback(result?.contains("true") == true)
        }
    }

    private fun discardPendingPlayerActions() {
        if (pendingPlayerActions.isEmpty()) return
        val pending = pendingPlayerActions.values.toList()
        pendingPlayerActions.clear()
        for (item in pending) menuHandler.removeCallbacks(item.timeout)
    }

    private fun requestPlayerAction(
        action: String,
        timeoutMs: Long,
        jsCall: (String) -> String,
        callback: (JSONObject) -> Unit,
    ) {
        if (!::webView.isInitialized) {
            callback(JSONObject().put("action", action).put("ok", false).put("reason", "unavailable"))
            return
        }
        val requestId = ++playerActionSeq
        val token = pageToken
        val timeout = Runnable {
            val pending = pendingPlayerActions.remove(requestId) ?: return@Runnable
            pending.callback(
                JSONObject()
                    .put("action", action)
                    .put("requestId", requestId.toString())
                    .put("ok", false)
                    .put("reason", "timeout"),
            )
        }
        pendingPlayerActions[requestId] = PendingPlayerAction(
            requestId = requestId,
            action = action,
            pageToken = token,
            timeout = timeout,
            callback = callback,
        )
        menuHandler.postDelayed(timeout, timeoutMs)
        val js = jsCall(requestId.toString())
        webView.evaluateJavascript(js) { result ->
            if (result?.contains("true") == true) return@evaluateJavascript
            val pending = pendingPlayerActions.remove(requestId) ?: return@evaluateJavascript
            menuHandler.removeCallbacks(pending.timeout)
            if (pending.pageToken == pageToken) {
                pending.callback(
                    JSONObject()
                        .put("action", action)
                        .put("requestId", requestId.toString())
                        .put("ok", false)
                        .put("reason", "unavailable"),
                )
            }
        }
    }

    private fun onPlayerActionMessage(json: JSONObject) {
        if (!isValidPageMessage(json)) return
        val action = json.optString("action", "")
        val requestId = json.optString("requestId", "").toLongOrNull() ?: return
        val pending = pendingPlayerActions.remove(requestId) ?: return
        menuHandler.removeCallbacks(pending.timeout)
        if (pending.action != action || pending.pageToken != pageToken) return
        pending.callback(json)
    }

    private fun cancelPendingPlayerWork(reason: String) {
        preferenceRunSeq++
        discardPendingPlayerActions()
        if (::webView.isInitialized) {
            webView.evaluateJavascript(
                "window.__tvCancelPlayerActions && window.__tvCancelPlayerActions(${JSONObject.quote(reason)});",
                null,
            )
        }
    }

    private fun showTranslatorFailure(reason: String) {
        when (reason) {
            "missing_translator", "translator_disabled", "translator_ambiguous" ->
                Toast.makeText(this, R.string.player_translator_unavailable, Toast.LENGTH_SHORT).show()
            "episode_unavailable" ->
                Toast.makeText(this, R.string.player_translator_episode_unavailable, Toast.LENGTH_LONG).show()
            "sleep_stop", "cancelled", "superseded" -> Unit
            else -> Toast.makeText(this, R.string.player_translator_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showQualityFailure(reason: String) {
        when (reason) {
            "quality_unavailable" ->
                Toast.makeText(this, R.string.player_quality_unavailable, Toast.LENGTH_SHORT).show()
            "sleep_stop", "cancelled", "superseded" -> Unit
            else -> Toast.makeText(this, R.string.player_quality_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSubtitleFailure(reason: String) {
        when (reason) {
            "track_unavailable" ->
                Toast.makeText(this, R.string.player_subtitles_track_unavailable, Toast.LENGTH_SHORT).show()
            "sleep_stop", "cancelled", "superseded" -> Unit
            else -> Toast.makeText(this, R.string.player_subtitles_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showQualityMessage(message: QualityRules.Message) {
        when (message) {
            QualityRules.Message.UNKNOWN_ORDER ->
                Toast.makeText(this, R.string.player_quality_unknown_order, Toast.LENGTH_LONG).show()
            QualityRules.Message.LIST_UNAVAILABLE, QualityRules.Message.LIST_FORMAT ->
                Toast.makeText(this, R.string.player_quality_list_unavailable, Toast.LENGTH_LONG).show()
            QualityRules.Message.NONE -> Unit
        }
    }

    private fun showTranslatorDialog(translators: JSONArray) {
        val labels = ArrayList<String>()
        val ids = ArrayList<String>()
        val names = ArrayList<String>()
        var activeIndex = 0
        for (i in 0 until translators.length()) {
            val item = translators.optJSONObject(i) ?: continue
            val label = TranslatorRules.readableLabel(item.optString("label"))
            if (label.isEmpty()) continue
            val id = item.optString("id").trim()
            if (id.isEmpty()) continue
            val active = item.optBoolean("active", false)
            if (active) activeIndex = labels.size
            labels.add(if (active) "• $label" else label)
            ids.add(id)
            names.add(label)
        }
        if (labels.isEmpty()) {
            Toast.makeText(this, R.string.player_translator_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        pausePlaybackForDialog()
        showActionListDialog(
            title = getString(R.string.player_translator_title),
            labels = labels,
            initialFocusIndex = activeIndex,
            onDismiss = { releasePlayerDialog() },
        ) { which ->
            val id = ids.getOrNull(which) ?: return@showActionListDialog
            val label = names.getOrNull(which).orEmpty()
            chooseTranslator(id, label)
        }
    }

    private fun chooseTranslator(id: String, fallbackLabel: String) {
        val path = currentTitlePath() ?: return
        val token = pageToken
        preferenceRunSeq++
        captureDialogPlayback { desiredPlaying ->
            if (token != pageToken || isFinishing || isDestroyed) return@captureDialogPlayback
            if (path != currentTitlePath()) return@captureDialogPlayback
            discardPendingPlayerActions()
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "window.__tvCancelPlayerActions && window.__tvCancelPlayerActions('superseded');",
                    null,
                )
            }
            requestPlayerAction(
                action = "translator",
                timeoutMs = 34_000L,
                jsCall = { requestId ->
                    "(function(){try{return !!(window.__tvSetTranslatorById && " +
                        "window.__tvSetTranslatorById(${JSONObject.quote(id)}, " +
                        "${JSONObject.quote(requestId)}, $desiredPlaying, ${JSONObject.quote(fallbackLabel)}));}" +
                        "catch(e){return false;}})()"
                },
            ) { result ->
                if (token != pageToken || path != currentTitlePath()) return@requestPlayerAction
                if (!result.optBoolean("ok", false)) {
                    showTranslatorFailure(result.optString("reason", ""))
                    return@requestPlayerAction
                }
                val confirmedId = result.optString("translatorId", "").trim()
                val actualLabel = TranslatorRules.readableLabel(result.optString("label", ""))
                if (!TranslatorRules.confirmsSelection(id, fallbackLabel, confirmedId, actualLabel)) {
                    showTranslatorFailure("switch_failed")
                    return@requestPlayerAction
                }
                libraryExecutor.execute {
                    val saved = runCatching {
                        libraryStore.saveTranslatorPreference(
                            path, confirmedId, actualLabel, System.currentTimeMillis(),
                        )
                    }
                    menuHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (token != pageToken || path != currentTitlePath()) return@post
                        saved.onFailure { error ->
                            Toast.makeText(
                                this,
                                getString(R.string.library_db_error, error.message ?: ""),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        saved.onSuccess { ok ->
                            if (!ok) {
                                Toast.makeText(
                                    this,
                                    R.string.player_translator_failed,
                                    Toast.LENGTH_SHORT,
                                ).show()
                                return@onSuccess
                            }
                            Toast.makeText(
                                this,
                                getString(R.string.player_translator_selected, actualLabel),
                                Toast.LENGTH_SHORT,
                            ).show()
                            webView.evaluateJavascript(
                                "window.__tvSendCardMeta && window.__tvSendCardMeta(true);",
                                null,
                            )
                            scheduleCurrentPagePreferences(
                                includeTranslator = false,
                                includeQuality = true,
                                includeSubtitles = true,
                                delayMs = 220,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun showQualityDialog(qualities: JSONArray, currentQuality: String) {
        val labels = ArrayList<String>()
        val indices = ArrayList<Int>()
        val optionLabels = ArrayList<String>()
        var activeIndex = 0
        for (i in 0 until qualities.length()) {
            val item = qualities.optJSONObject(i) ?: continue
            val label = item.optString("label").replace(Regex("\\s+"), " ").trim()
            if (label.isEmpty()) continue
            val index = item.optInt("index", i)
            val active = item.optBoolean("active", false) ||
                label.equals(currentQuality.trim(), ignoreCase = true)
            val premium = item.optBoolean("premium", false)
            val display = if (premium) {
                getString(R.string.player_quality_premium_suffix, label)
            } else {
                label
            }
            if (active) activeIndex = labels.size
            labels.add(if (active) "• $display" else display)
            indices.add(index)
            optionLabels.add(label)
        }
        if (labels.isEmpty()) {
            Toast.makeText(this, R.string.player_quality_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        pausePlaybackForDialog()
        showActionListDialog(
            title = getString(R.string.player_quality_title),
            labels = labels,
            initialFocusIndex = activeIndex,
            onDismiss = { releasePlayerDialog() },
        ) { which ->
            val index = indices.getOrNull(which) ?: return@showActionListDialog
            val label = optionLabels.getOrNull(which) ?: return@showActionListDialog
            chooseQuality(index, label)
        }
    }

    private fun chooseQuality(index: Int, label: String) {
        val path = currentTitlePath() ?: return
        val token = pageToken
        preferenceRunSeq++
        captureDialogPlayback { desiredPlaying ->
            if (token != pageToken || isFinishing || isDestroyed) return@captureDialogPlayback
            if (path != currentTitlePath()) return@captureDialogPlayback
            discardPendingPlayerActions()
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "window.__tvCancelPlayerActions && window.__tvCancelPlayerActions('superseded');",
                    null,
                )
            }
            requestPlayerAction(
                action = "quality",
                timeoutMs = 22_000L,
                jsCall = { requestId ->
                    "(function(){try{return !!(window.__tvSetQualityByIndex && " +
                        "window.__tvSetQualityByIndex($index, ${JSONObject.quote(label)}, " +
                        "${JSONObject.quote(requestId)}, $desiredPlaying));}catch(e){return false;}})()"
                },
            ) { result ->
                if (token != pageToken || path != currentTitlePath()) return@requestPlayerAction
                if (!result.optBoolean("ok", false)) {
                    showQualityFailure(result.optString("reason", ""))
                    return@requestPlayerAction
                }
                val actual = result.optString("actual", "").trim().ifBlank { label }
                Toast.makeText(
                    this,
                    getString(R.string.player_quality_selected, actual),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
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
            .setPositiveButton(R.string.action_ok) { _, _ ->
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
            .setNegativeButton(R.string.action_cancel, null)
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
        if (!isTitlePage()) return
        val path = currentTitlePath() ?: return
        val token = pageToken
        preferenceRunSeq++
        requestPlayerAction(
            action = "collectSubtitles",
            timeoutMs = 9_000L,
            jsCall = { requestId ->
                "(function(){try{return !!(window.__tvCollectSubtitles && " +
                    "window.__tvCollectSubtitles(${JSONObject.quote(requestId)}));}catch(e){return false;}})()"
            },
        ) { result ->
            if (token != pageToken || path != currentTitlePath() || isFinishing || isDestroyed) {
                return@requestPlayerAction
            }
            if (!result.optBoolean("ok", false)) {
                Toast.makeText(this, R.string.player_subtitles_empty, Toast.LENGTH_SHORT).show()
                showSubtitlesDialogWithTracks(JSONArray(), false, path, token)
                return@requestPlayerAction
            }
            val tracks = result.optJSONArray("tracks") ?: JSONArray()
            val off = result.optBoolean("off", true) ||
                (0 until tracks.length()).none { tracks.optJSONObject(it)?.optBoolean("active", false) == true }
            if (tracks.length() == 0) {
                Toast.makeText(this, R.string.player_subtitles_empty, Toast.LENGTH_SHORT).show()
            }
            showSubtitlesDialogWithTracks(tracks, off, path, token)
        }
    }

    private fun showSubtitlesDialogWithTracks(
        tracks: JSONArray,
        offActive: Boolean,
        path: String,
        token: Long,
    ) {
        if (token != pageToken || path != currentTitlePath()) return
        val labels = ArrayList<String>()
        val choices = ArrayList<JSONObject>()
        labels.add(getString(R.string.player_subtitles_off))
        choices.add(JSONObject().put("mode", "off"))
        var activeIndex = if (offActive) 0 else 0
        var anyActiveTrack = false
        for (i in 0 until tracks.length()) {
            val track = tracks.optJSONObject(i) ?: continue
            val id = track.optString("id", "").trim()
            val label = track.optString("label", "").replace(Regex("\\s+"), " ").trim()
            if (id.isEmpty() || label.isEmpty()) continue
            val active = track.optBoolean("active", false) && !offActive
            if (active) {
                anyActiveTrack = true
                activeIndex = labels.size
            }
            labels.add(if (active) "• $label" else label)
            choices.add(
                JSONObject()
                    .put("mode", "track")
                    .put("id", id)
                    .put("source", track.optString("source", "playerjs"))
                    .put("label", label)
                    .put("language", track.optString("language", "")),
            )
        }
        if (!anyActiveTrack) activeIndex = 0
        pausePlaybackForDialog()
        showActionListDialog(
            title = getString(R.string.player_subtitles_title),
            labels = labels,
            initialFocusIndex = activeIndex,
            onDismiss = { releasePlayerDialog() },
        ) { which ->
            val choice = choices.getOrNull(which) ?: return@showActionListDialog
            chooseSubtitle(choice, path, token)
        }
    }

    private fun chooseSubtitle(choice: JSONObject, path: String, token: Long) {
        preferenceRunSeq++
        captureDialogPlayback { desiredPlaying ->
            if (token != pageToken || isFinishing || isDestroyed) return@captureDialogPlayback
            if (path != currentTitlePath()) return@captureDialogPlayback
            discardPendingPlayerActions()
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "window.__tvCancelPlayerActions && window.__tvCancelPlayerActions('superseded');",
                    null,
                )
            }
            val choiceText = choice.toString()
            requestPlayerAction(
                action = "subtitle",
                timeoutMs = 15_000L,
                jsCall = { requestId ->
                    "(function(){try{return !!(window.__tvSetSubtitleChoice && " +
                        "window.__tvSetSubtitleChoice($choiceText, ${JSONObject.quote(requestId)}, " +
                        "$desiredPlaying));}catch(e){return false;}})()"
                },
            ) { result ->
                if (token != pageToken || path != currentTitlePath()) return@requestPlayerAction
                if (!result.optBoolean("ok", false)) {
                    showSubtitleFailure(result.optString("reason", ""))
                    return@requestPlayerAction
                }
                val requestingOff = choice.optString("mode") == "off"
                if (!requestingOff && result.optBoolean("off", false)) {
                    showSubtitleFailure("track_unconfirmed")
                    return@requestPlayerAction
                }
                val activeId = result.optString("activeId", "").trim()
                if (!requestingOff && activeId.isNotEmpty() && activeId != choice.optString("id")) {
                    showSubtitleFailure("track_unconfirmed")
                    return@requestPlayerAction
                }
                val trackId = if (requestingOff) "" else activeId.ifBlank { choice.optString("id") }
                val trackLabel = if (requestingOff) {
                    ""
                } else {
                    result.optString("activeLabel", "").trim().ifBlank { choice.optString("label") }
                }
                val language = if (requestingOff) "" else result.optString("language", choice.optString("language"))
                libraryExecutor.execute {
                    val saved = runCatching {
                        libraryStore.saveSubtitlePreference(
                            path,
                            trackId,
                            trackLabel,
                            language,
                            requestingOff,
                            System.currentTimeMillis(),
                        )
                    }
                    menuHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (token != pageToken || path != currentTitlePath()) return@post
                        saved.onFailure { error ->
                            Toast.makeText(
                                this,
                                getString(R.string.library_db_error, error.message ?: ""),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        saved.onSuccess { ok ->
                            if (!ok) {
                                Toast.makeText(
                                    this,
                                    R.string.player_subtitles_failed,
                                    Toast.LENGTH_SHORT,
                                ).show()
                                return@onSuccess
                            }
                            if (requestingOff) {
                                Toast.makeText(
                                    this,
                                    R.string.player_subtitles_off_selected,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                Toast.makeText(
                                    this,
                                    getString(R.string.player_subtitles_selected, trackLabel),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun schedulePlaybackPreferencesForPage(delayMs: Long = 700L, attempt: Int = 0) {
        val token = pageToken
        menuHandler.postDelayed({
            if (token != pageToken || isFinishing || isDestroyed) return@postDelayed
            if (!isTitlePage() || pageHadError) return@postDelayed
            if (pendingResume != null || pendingStartOverPath != null) return@postDelayed
            if (pendingPlayerActions.isNotEmpty() || playerDialogDepth > 0) {
                if (attempt < 60) schedulePlaybackPreferencesForPage(450L, attempt + 1)
                return@postDelayed
            }
            startPlaybackPreferencesForCurrentPage("page_ready")
        }, delayMs)
    }

    private fun scheduleCurrentPagePreferences(
        includeTranslator: Boolean,
        includeQuality: Boolean,
        includeSubtitles: Boolean,
        delayMs: Long = 180L,
    ) {
        if (!isTitlePage()) return
        val token = pageToken
        menuHandler.postDelayed({
            if (token != pageToken || isFinishing || isDestroyed) return@postDelayed
            if (!isTitlePage() || pageHadError) return@postDelayed
            if (pendingResume != null || pendingStartOverPath != null) return@postDelayed
            startPlaybackPreferencesForCurrentPage(
                "settings",
                includeTranslator,
                includeQuality,
                includeSubtitles,
            )
        }, delayMs)
    }

    private fun isPreferenceRunCurrent(token: Long, runId: Long, path: String): Boolean {
        if (isFinishing || isDestroyed) return false
        if (token != pageToken || runId != preferenceRunSeq) return false
        if (pageHadError || !isTitlePage()) return false
        if (currentTitlePath() != path) return false
        val pendingStop = sleepStopPendingPath
        if (pendingStop != null && pendingStop == path) return false
        return true
    }

    private fun startPlaybackPreferencesForCurrentPage(
        reason: String,
        includeTranslator: Boolean = true,
        includeQuality: Boolean = true,
        includeSubtitles: Boolean = true,
        retry: Int = 0,
    ) {
        if (isFinishing || isDestroyed || !isTitlePage() || pageHadError) return
        val path = currentTitlePath() ?: return
        val token = pageToken
        if (pendingResume != null || pendingStartOverPath != null) return
        if (pendingPlayerActions.isNotEmpty() || playerDialogDepth > 0) return
        if (sleepStopPendingPath == path) return
        if (!libraryReady) {
            if (retry < 12) {
                menuHandler.postDelayed({
                    if (token == pageToken) {
                        startPlaybackPreferencesForCurrentPage(
                            reason, includeTranslator, includeQuality, includeSubtitles, retry + 1,
                        )
                    }
                }, 300L)
            }
            return
        }
        val runId = ++preferenceRunSeq
        discardPendingPlayerActions()
        if (::webView.isInitialized) {
            webView.evaluateJavascript(
                "window.__tvCancelPlayerActions && window.__tvCancelPlayerActions('superseded');",
                null,
            )
        }
        libraryExecutor.execute {
            val prefs = runCatching { libraryStore.getMaterialPreferences(path) }.getOrNull()
            menuHandler.post {
                if (!isPreferenceRunCurrent(token, runId, path)) return@post
                runPreferenceTranslatorStep(token, runId, path, prefs, includeTranslator) {
                    if (!isPreferenceRunCurrent(token, runId, path)) return@runPreferenceTranslatorStep
                    runPreferenceQualityStep(token, runId, path, includeQuality) {
                        if (!isPreferenceRunCurrent(token, runId, path)) return@runPreferenceQualityStep
                        runPreferenceSubtitleStep(token, runId, path, prefs, includeSubtitles) { }
                    }
                }
            }
        }
    }

    private fun requestPlayerInfoForPreferences(
        token: Long,
        runId: Long,
        path: String,
        callback: (JSONObject?) -> Unit,
    ) {
        if (!isPreferenceRunCurrent(token, runId, path) || !::webView.isInitialized) return
        webView.evaluateJavascript(
            "(window.__tvPlayerInfo && window.__tvPlayerInfo()) || null",
        ) { result ->
            if (!isPreferenceRunCurrent(token, runId, path)) return@evaluateJavascript
            callback(runCatching { JSONObject(result) }.getOrNull())
        }
    }

    private fun runPreferenceTranslatorStep(
        token: Long,
        runId: Long,
        path: String,
        prefs: MaterialPreferences?,
        includeTranslator: Boolean,
        onDone: () -> Unit,
    ) {
        if (!includeTranslator || prefs == null || prefs.translatorId.isBlank()) {
            onDone()
            return
        }
        val savedId = prefs.translatorId
        val savedLabel = prefs.translatorLabel
        requestPlayerInfoForPreferences(token, runId, path) { info ->
            if (!isPreferenceRunCurrent(token, runId, path)) return@requestPlayerInfoForPreferences
            if (info == null) {
                onDone()
                return@requestPlayerInfoForPreferences
            }
            val translators = info.optJSONArray("translators") ?: JSONArray()
            val options = ArrayList<TranslatorRules.Option>()
            for (i in 0 until translators.length()) {
                val item = translators.optJSONObject(i) ?: continue
                val id = item.optString("id", "").trim()
                val label = TranslatorRules.readableLabel(item.optString("label", ""))
                if (id.isEmpty() || label.isEmpty()) continue
                options.add(
                    TranslatorRules.Option(
                        id = id,
                        label = label,
                        active = item.optBoolean("active", false),
                        disabled = item.optBoolean("disabled", false),
                    ),
                )
            }
            val match = TranslatorRules.resolve(savedId, savedLabel, options)
            val candidate = match.option
            if (match.kind == TranslatorRules.MatchKind.MISSING ||
                match.kind == TranslatorRules.MatchKind.AMBIGUOUS ||
                candidate == null ||
                candidate.disabled
            ) {
                Toast.makeText(this, R.string.saved_translator_unavailable, Toast.LENGTH_LONG).show()
                onDone()
                return@requestPlayerInfoForPreferences
            }
            // Активность проверяем именно у найденной пары ID+название,
            // а не по одному ID: при дубле ID активным может быть другой вариант.
            if (candidate.active) {
                onDone()
                return@requestPlayerInfoForPreferences
            }
            val expectedLabel = candidate.label
            requestPlayerAction(
                action = "translator",
                timeoutMs = 34_000L,
                jsCall = { requestId ->
                    "(function(){try{return !!(window.__tvSetTranslatorById && " +
                        "window.__tvSetTranslatorById(${JSONObject.quote(savedId)}, " +
                        "${JSONObject.quote(requestId)}, undefined, ${JSONObject.quote(expectedLabel)}));}" +
                        "catch(e){return false;}})()"
                },
            ) { result ->
                if (!isPreferenceRunCurrent(token, runId, path)) return@requestPlayerAction
                val confirmedId = result.optString("translatorId", "").trim()
                val confirmedLabel = TranslatorRules.readableLabel(result.optString("label", ""))
                val confirmed = result.optBoolean("ok", false) &&
                    TranslatorRules.confirmsSelection(
                        savedId,
                        expectedLabel,
                        confirmedId,
                        confirmedLabel,
                    )
                if (confirmed) {
                    webView.evaluateJavascript(
                        "window.__tvSendCardMeta && window.__tvSendCardMeta(true);",
                        null,
                    )
                } else {
                    val reason = result.optString("reason", "")
                    if (reason !in listOf("sleep_stop", "cancelled", "superseded")) {
                        Toast.makeText(this, R.string.saved_translator_unavailable, Toast.LENGTH_LONG).show()
                    }
                }
                onDone()
            }
        }
    }

    private fun runPreferenceQualityStep(
        token: Long,
        runId: Long,
        path: String,
        includeQuality: Boolean,
        onDone: () -> Unit,
    ) {
        if (!includeQuality) {
            onDone()
            return
        }
        val preference = settings.qualityPreference
        if (preference == QualityRules.PREF_AUTO) {
            onDone()
            return
        }
        attemptPreferenceQuality(token, runId, path, preference, 0, onDone)
    }

    private fun attemptPreferenceQuality(
        token: Long,
        runId: Long,
        path: String,
        preference: String,
        attempt: Int,
        onDone: () -> Unit,
    ) {
        if (!isPreferenceRunCurrent(token, runId, path)) return
        requestPlayerInfoForPreferences(token, runId, path) { info ->
            if (!isPreferenceRunCurrent(token, runId, path)) return@requestPlayerInfoForPreferences
            val qualities = info?.optJSONArray("qualities") ?: JSONArray()
            val valid = info?.optBoolean("qualitiesValid", false) ?: false
            if (info == null || !info.optBoolean("hasVideo", false) || !valid || qualities.length() == 0) {
                if (attempt < 8) {
                    menuHandler.postDelayed({
                        if (isPreferenceRunCurrent(token, runId, path)) {
                            attemptPreferenceQuality(token, runId, path, preference, attempt + 1, onDone)
                        }
                    }, 350L)
                } else {
                    showQualityMessage(QualityRules.Message.LIST_UNAVAILABLE)
                    onDone()
                }
                return@requestPlayerInfoForPreferences
            }
            val options = ArrayList<QualityRules.Option>()
            for (i in 0 until qualities.length()) {
                val obj = qualities.optJSONObject(i) ?: continue
                val label = obj.optString("label", "").replace(Regex("\\s+"), " ").trim()
                if (label.isEmpty()) continue
                options.add(
                    QualityRules.Option(
                        index = obj.optInt("index", i),
                        label = label,
                        premium = obj.optBoolean("premium", false),
                    ),
                )
            }
            val decision = QualityRules.select(preference, options, validList = true)
            when (decision.kind) {
                QualityRules.ActionKind.KEEP_SITE -> {
                    showQualityMessage(decision.message)
                    onDone()
                }
                QualityRules.ActionKind.APPLY -> {
                    val target = decision.target
                    if (target == null) {
                        onDone()
                        return@requestPlayerInfoForPreferences
                    }
                    val current = info.optString("quality", "").trim()
                    if (current.equals(target.label, ignoreCase = true)) {
                        Toast.makeText(
                            this,
                            getString(R.string.player_quality_selected, target.label),
                            Toast.LENGTH_SHORT,
                        ).show()
                        onDone()
                        return@requestPlayerInfoForPreferences
                    }
                    requestPlayerAction(
                        action = "quality",
                        timeoutMs = 20_000L,
                        jsCall = { requestId ->
                            "(function(){try{return !!(window.__tvSetQualityByIndex && " +
                                "window.__tvSetQualityByIndex(${target.index}, " +
                                "${JSONObject.quote(target.label)}, ${JSONObject.quote(requestId)}));}" +
                                "catch(e){return false;}})()"
                        },
                    ) { result ->
                        if (!isPreferenceRunCurrent(token, runId, path)) return@requestPlayerAction
                        if (result.optBoolean("ok", false)) {
                            val actual = result.optString("actual", "").trim().ifBlank { target.label }
                            Toast.makeText(
                                this,
                                getString(R.string.player_quality_selected, actual),
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            val reason = result.optString("reason", "")
                            if (reason !in listOf("sleep_stop", "cancelled", "superseded")) {
                                Toast.makeText(
                                    this,
                                    R.string.player_quality_failed,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                        onDone()
                    }
                }
            }
        }
    }

    private fun runPreferenceSubtitleStep(
        token: Long,
        runId: Long,
        path: String,
        prefs: MaterialPreferences?,
        includeSubtitles: Boolean,
        onDone: () -> Unit,
    ) {
        if (!includeSubtitles || !settings.subtitleAutoApply) {
            onDone()
            return
        }
        val hasMaterialPreference = prefs != null &&
            (prefs.subtitleExplicitOff || prefs.subtitleId.isNotBlank())
        if (!hasMaterialPreference && settings.subtitleDefaultLanguage == SubtitleRules.LANG_OFF) {
            onDone()
            return
        }
        requestPlayerAction(
            action = "collectSubtitles",
            timeoutMs = 9_000L,
            jsCall = { requestId ->
                "(function(){try{return !!(window.__tvCollectSubtitles && " +
                    "window.__tvCollectSubtitles(${JSONObject.quote(requestId)}));}catch(e){return false;}})()"
            },
        ) { result ->
            if (!isPreferenceRunCurrent(token, runId, path)) return@requestPlayerAction
            if (!result.optBoolean("ok", false)) {
                showSubtitleFailure(result.optString("reason", ""))
                onDone()
                return@requestPlayerAction
            }
            val arr = result.optJSONArray("tracks") ?: JSONArray()
            val tracks = ArrayList<SubtitleRules.Track>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val label = obj.optString("label", "").trim()
                if (id.isEmpty() || label.isEmpty()) continue
                tracks.add(
                    SubtitleRules.Track(
                        id = id,
                        label = label,
                        language = obj.optString("language", "").trim(),
                        source = obj.optString("source", "playerjs"),
                    ),
                )
            }
            val decision = SubtitleRules.decide(
                autoApply = true,
                explicitOff = prefs?.subtitleExplicitOff == true,
                savedTrackId = prefs?.subtitleId?.takeIf { it.isNotBlank() },
                defaultLanguage = settings.subtitleDefaultLanguage,
                tracks = tracks,
            )
            when (decision.notice) {
                SubtitleRules.Notice.SAVED_TRACK_UNAVAILABLE ->
                    Toast.makeText(this, R.string.saved_subtitle_track_unavailable, Toast.LENGTH_LONG).show()
                SubtitleRules.Notice.DEFAULT_LANGUAGE_UNAVAILABLE ->
                    Toast.makeText(this, R.string.subtitle_default_language_unavailable, Toast.LENGTH_LONG).show()
                SubtitleRules.Notice.DEFAULT_USED_AFTER_SAVED_MISSING ->
                    Toast.makeText(this, R.string.subtitle_default_used_after_saved_missing, Toast.LENGTH_LONG).show()
                SubtitleRules.Notice.NONE -> Unit
            }
            when (decision.action) {
                SubtitleRules.Action.SITE -> onDone()
                SubtitleRules.Action.OFF -> applyAutoSubtitleChoice(
                    token, runId, path, JSONObject().put("mode", "off"), onDone,
                )
                SubtitleRules.Action.SELECT -> {
                    val track = decision.track
                    if (track == null) {
                        onDone()
                        return@requestPlayerAction
                    }
                    val choice = JSONObject()
                        .put("mode", "track")
                        .put("id", track.id)
                        .put("source", track.source)
                        .put("label", track.label)
                        .put("language", track.language)
                    applyAutoSubtitleChoice(token, runId, path, choice, onDone)
                }
            }
        }
    }

    private fun applyAutoSubtitleChoice(
        token: Long,
        runId: Long,
        path: String,
        choice: JSONObject,
        onDone: () -> Unit,
    ) {
        val choiceText = choice.toString()
        requestPlayerAction(
            action = "subtitle",
            timeoutMs = 15_000L,
            jsCall = { requestId ->
                "(function(){try{return !!(window.__tvSetSubtitleChoice && " +
                    "window.__tvSetSubtitleChoice($choiceText, ${JSONObject.quote(requestId)}));}" +
                    "catch(e){return false;}})()"
            },
        ) { result ->
            if (!isPreferenceRunCurrent(token, runId, path)) return@requestPlayerAction
            if (!result.optBoolean("ok", false)) {
                showSubtitleFailure(result.optString("reason", ""))
            }
            onDone()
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
            .setPositiveButton(R.string.action_ok, null)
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
            .put("subtitleBackground", settings.subtitleBackground)
            .put("cursorControl", settings.cursorControl)
            .put("catalogColumns", CatalogDensity.sanitize(settings.catalogColumns))
            .put("catalogColumnsEffective", CatalogDensity.effectiveColumns(settings.catalogColumns, currentWidthDp()))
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
        const val SETTING_START = 7
        const val SETTING_DENSITY = 8
        const val SETTING_AUTO_NEXT_EPISODE = 9
        const val SETTING_AUTO_NEXT_SEASON = 10
        const val SETTING_SUBTITLE_BACKGROUND = 11
        const val SETTING_SUBTITLE_AUTO_APPLY = 12
        const val SLEEP_TIMER_TICK_MS = 500L
        const val SLEEP_TIMER_RESUME_REAPPLY_MS = 700L
        const val SLEEP_TIMER_RESUME_RETRY_COUNT = 4
        const val AUTO_NEXT_JS_TIMEOUT_MS = 15_000L
        const val AUTO_NEXT_NATIVE_TIMEOUT_MS = 18_000L
        const val FAVORITES_PAGE_SIZE = 60
        const val HISTORY_PAGE_SIZE = 60
        const val SEARCH_DELIVERY_MAX_ATTEMPTS = 12
        const val SEARCH_DELIVERY_RETRY_MS = 450L
        const val EMPTY_SEARCH = "search"
        const val EMPTY_CATALOG = "catalog"
        const val CHALLENGE_VERIFY_MAX_ATTEMPTS = 2
        const val CHALLENGE_VERIFY_DELAY_MS = 2_500L
        const val LOADING_VERIFY_MAX_ATTEMPTS = 3
        const val LOADING_VERIFY_DELAY_MS = 700L
        const val MIRROR_PROBE_CONNECT_TIMEOUT_MS = 3_500
        const val MIRROR_PROBE_READ_TIMEOUT_MS = 4_000
        const val MIRROR_PROBE_BUDGET_MS = 4_500L
        const val MIRROR_PROBE_PACKAGE_BUDGET_MS = 9_500L
        const val MIRROR_PROBE_MAX_PARALLEL = 3
        const val STATE_SEARCH_ROUTE = "stage3_search_route"
        const val STATE_FAILED_TARGET = "stage3_failed_target"
        const val STATE_SEARCH_DIALOG_OPEN = "stage3_search_dialog_open"
        const val STATE_SEARCH_DIALOG_QUERY = "stage3_search_dialog_query"
        const val STATE_SEARCH_DIALOG_COLD = "stage3_search_dialog_cold"
        const val STATE_PENDING_SEARCH_QUERY = "stage3_pending_search_query"
        const val STATE_LIB_SCREEN = "stage2_lib_screen"
        const val STATE_LIB_FILTER = "stage2_lib_filter"
        const val STATE_LIB_CATEGORY = "stage2_lib_category"
        const val STATE_LIB_FROM_COLD = "stage2_lib_from_cold"
        const val STATE_LIB_POS = "stage2_lib_pos"
        const val STATE_LIB_TOP = "stage2_lib_top"
        const val STATE_LIB_FOCUS = "stage2_lib_focus"
        const val STATE_RETURN_PRESENT = "stage2_return_present"
        const val STATE_RETURN_SCREEN = "stage2_return_screen"
        const val STATE_RETURN_FILTER = "stage2_return_filter"
        const val STATE_RETURN_CATEGORY = "stage2_return_category"
        const val STATE_RETURN_POS = "stage2_return_pos"
        const val STATE_RETURN_TOP = "stage2_return_top"
        const val STATE_RETURN_FOCUS = "stage2_return_focus"
        const val STATE_RETURN_COLD = "stage2_return_cold"
        const val STATE_OPENED_CARD_PATH = "stage2_opened_card_path"
        val EXPLICIT_PLAY_KEYS = setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_HEADSETHOOK,
        )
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

    private data class MirrorDialogRow(
        val origin: String,
        val host: String,
        val isCurrent: Boolean,
        val homeIndex: Int,
        val targetIndex: Int?,
        val targetUrl: String?,
        val view: TextView,
    )

    private data class PendingResume(
        val entry: HistoryRecord,
        val targetPath: String,
        val url: String,
        var attempts: Int = 0,
        var evaluated: Boolean = false,
        val token: Long,
    )

    private data class PendingLibraryOpen(
        val screen: LibraryScreen,
        val fromColdStart: Boolean,
        val restoreState: LibraryReturnState?,
    )
}

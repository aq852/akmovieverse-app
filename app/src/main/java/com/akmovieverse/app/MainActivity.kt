package com.akmovieverse.app

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.akmovieverse.app.databinding.ActivityMainBinding
import com.akmovieverse.app.network.MirrorResolver
import com.akmovieverse.app.network.NetworkMonitor
import com.akmovieverse.app.prefs.AppPreferences
import com.akmovieverse.app.ui.AnnouncementChecker
import com.akmovieverse.app.ui.DownloadsDialog
import com.akmovieverse.app.ui.MenuBottomSheet
import com.akmovieverse.app.ui.ShareHelper
import com.akmovieverse.app.update.AppUpdater
import com.akmovieverse.app.update.UpdateCheckWorker
import com.akmovieverse.app.webview.AkAppBridge
import com.akmovieverse.app.webview.ExternalLinkHandler
import com.akmovieverse.app.webview.StreamWebChromeClient
import com.akmovieverse.app.webview.StreamWebViewClient
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var appUpdater: AppUpdater
    private lateinit var streamChromeClient: StreamWebChromeClient

    private var appHosts: Set<String> = setOf(
        "akmovieverse.vercel.app",
        "aonestream.netlify.app"
    )
    private var activeMirrorUrl: String? = null
    private var pendingDeepLinkUrl: String? = null
    private var lastDetectedStreamUrl: String? = null
    private var lastStreamReferer: String? = null
    private var mobileUserAgent: String = ""
    private var wasOffline = false
    private var isResolvingMirror = false
    private var isTouchLocked = false
    private var isAppUnlocked = false
    private var lastBackPressedMs = 0L
    private var logoPulseAnimator: ObjectAnimator? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPreferences(this)
        setupSystemBarInsets()
        networkMonitor = NetworkMonitor(this)
        appUpdater = AppUpdater(this, lifecycleScope, prefs)

        setupSwipeRefresh()
        setupWebView()
        startLoadingAnimation()
        setupTouchLock()
        setupBiometricLock()
        setupBackNavigation()
        setupOfflineRetry()
        observeConnectivity()

        pendingDeepLinkUrl = extractDeepLinkUrl(intent)
        UpdateCheckWorker.schedule(this)
        requestNotificationPermissionIfNeeded()

        if (networkMonitor.checkCurrentConnectivity()) {
            resolveAndLoadMirror()
            appUpdater.checkForUpdates(
                manualCheck = intent.getBooleanExtra(UpdateCheckWorker.EXTRA_TRIGGER_UPDATE, false)
            )
            AnnouncementChecker.check(this, lifecycleScope, prefs) { url ->
                if (url.contains("t.me/") || url.startsWith("tg:")) {
                    ExternalLinkHandler.openTelegramLink(this, url)
                } else {
                    binding.webView.loadUrl(url)
                }
            }
        } else {
            showOfflineState(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        if (intent.getBooleanExtra(UpdateCheckWorker.EXTRA_TRIGGER_UPDATE, false)) {
            appUpdater.checkForUpdates(manualCheck = true)
        }

        val deepUrl = extractDeepLinkUrl(intent)
        if (!deepUrl.isNullOrBlank()) {
            if (activeMirrorUrl != null) {
                binding.webView.loadUrl(deepUrl)
            } else {
                pendingDeepLinkUrl = deepUrl
            }
        }
    }

    override fun onStart() {
        super.onStart()
        networkMonitor.start()
    }

    override fun onResume() {
        super.onResume()
        binding.webView.onResume()
        appUpdater.onResumeCheckPendingInstall()
    }

    override fun onPause() {
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!inPip) {
            binding.webView.onPause()
        }
        super.onPause()
    }

    override fun onStop() {
        networkMonitor.stop()
        super.onStop()
    }

    override fun onDestroy() {
        logoPulseAnimator?.cancel()
        binding.webView.apply {
            stopLoading()
            destroy()
        }
        super.onDestroy()
    }

    /**
     * Enters Picture-in-Picture ONLY when the user is actively in Fullscreen video mode
     * and has PiP enabled in the menu. Pressing Home on normal pages minimizes normally.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            prefs.pipEnabled &&
            streamChromeClient.isInFullscreen
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.btnFullscreenLock.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        if (!isInPictureInPictureMode) {
            binding.webView.onResume()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
            if (!streamChromeClient.isInFullscreen) {
                openNativeMenu()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun setupSystemBarInsets() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val insetTargets = listOf(
            binding.contentContainer,
            binding.loadingOverlay,
            binding.offlineOverlay
        )
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            insetTargets.forEach { target ->
                target.updatePadding(
                    left = bars.left,
                    top = bars.top,
                    right = bars.right,
                    bottom = bars.bottom
                )
            }
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(this, R.color.accent_sky)
        )
        binding.swipeRefresh.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(this, R.color.bg_surface)
        )
        binding.swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            binding.webView.scrollY > 0
        }
        binding.swipeRefresh.setOnRefreshListener {
            if (activeMirrorUrl != null) {
                binding.webView.reload()
            } else {
                resolveAndLoadMirror()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val webView = binding.webView
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            mobileUserAgent = userAgentString.replace("; wv)", ")")
            userAgentString = if (prefs.desktopModeEnabled) DESKTOP_USER_AGENT else mobileUserAgent
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(
            AkAppBridge(
                onOpenMenu = { runOnUiThread { openNativeMenu() } },
                onNavigating = {
                    runOnUiThread {
                        binding.pageProgressBar.visibility = View.VISIBLE
                        binding.pageProgressBar.isIndeterminate = true
                        binding.pageProgressBar.postDelayed({
                            binding.pageProgressBar.isIndeterminate = false
                            binding.pageProgressBar.visibility = View.GONE
                        }, 1400L)
                    }
                }
            ),
            "AkApp"
        )

        streamChromeClient = StreamWebChromeClient(
            activity = this,
            fullscreenWrapper = binding.fullscreenWrapper,
            fullscreenContainer = binding.fullscreenContainer,
            contentContainer = binding.contentContainer,
            appHostsProvider = { appHosts },
            onProgressChangedCallback = { progress ->
                if (progress in 1..99) {
                    binding.pageProgressBar.isIndeterminate = false
                    binding.pageProgressBar.visibility = View.VISIBLE
                    binding.pageProgressBar.progress = progress
                    if (progress >= 65) {
                        hideLoadingOverlaySmoothly()
                    }
                } else {
                    binding.pageProgressBar.visibility = View.GONE
                }
            },
            onFullscreenChangedCallback = { isFullscreen ->
                if (!isFullscreen) {
                    setTouchLocked(false)
                }
            }
        )

        webView.webChromeClient = streamChromeClient
        webView.webViewClient = StreamWebViewClient(
            context = this,
            appHostsProvider = { appHosts },
            adShieldEnabledProvider = { prefs.adShieldEnabled },
            onStreamDetectedCallback = { url, referer ->
                lastDetectedStreamUrl = url
                lastStreamReferer = referer
            },
            onPageStartedCallback = {
                lastDetectedStreamUrl = null
                binding.pageProgressBar.visibility = View.VISIBLE
            },
            onPageFinishedCallback = {
                binding.swipeRefresh.isRefreshing = false
                binding.pageProgressBar.visibility = View.GONE
                hideLoadingOverlaySmoothly()
                injectNativeHeaderMenu()
            },
            onMainFrameErrorCallback = {
                binding.swipeRefresh.isRefreshing = false
                if (!networkMonitor.checkCurrentConnectivity()) {
                    showOfflineState(true)
                }
            }
        )

        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            ExternalLinkHandler.downloadWith1dmOrFallback(
                context = this,
                url = url,
                contentDisposition = contentDisposition,
                mimeType = mimeType
            )
        }
    }

    private fun injectNativeHeaderMenu() {
        val js = """
            (function() {
              if (!window.AkApp) return;
              function swapMenuBtn() {
                var header = document.querySelector('header') || document.querySelector('nav');
                if (!header) return;
                if (header.querySelector('button[aria-label="App Menu"]')) {
                  var oldBtn = document.getElementById('ak-injected-menu-btn');
                  if (oldBtn && oldBtn.parentNode) oldBtn.parentNode.removeChild(oldBtn);
                  return;
                }
                if (document.getElementById('ak-injected-menu-btn')) return;
                var myListLink = header.querySelector('a[href="/my-list"]');
                if (!myListLink) return;
                var btn = document.createElement('button');
                btn.id = 'ak-injected-menu-btn';
                btn.type = 'button';
                btn.setAttribute('aria-label', 'App Menu');
                btn.className = 'flex h-8 w-8 items-center justify-center rounded-xl border border-white/10 bg-white/5 text-sky-400';
                btn.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="5" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="12" cy="19" r="1"/></svg>';
                btn.addEventListener('click', function(e) {
                  e.preventDefault();
                  e.stopPropagation();
                  window.AkApp.openMenu();
                });
                myListLink.style.display = 'none';
                myListLink.parentNode.insertBefore(btn, myListLink.nextSibling);
              }
              swapMenuBtn();
              setTimeout(swapMenuBtn, 600);
              setTimeout(swapMenuBtn, 1500);
              if (!window.__akHookedNav && window.history && window.history.pushState) {
                window.__akHookedNav = true;
                var origPush = window.history.pushState;
                window.history.pushState = function() {
                  if (window.AkApp && window.AkApp.notifyNavigating) {
                    window.AkApp.notifyNavigating();
                  }
                  return origPush.apply(this, arguments);
                };
              }
            })();
        """.trimIndent()
        binding.webView.evaluateJavascript(js, null)
    }

    private fun openNativeMenu() {
        MenuBottomSheet.show(
            context = this,
            prefs = prefs,
            detectedStreamUrl = lastDetectedStreamUrl,
            activeMirror = activeMirrorUrl,
            onPlayExternal = { streamUrl ->
                ExternalLinkHandler.openInExternalPlayer(this, streamUrl, lastStreamReferer)
            },
            onCastToTv = {
                ExternalLinkHandler.castToTv(this, lastDetectedStreamUrl, lastStreamReferer)
            },
            onShareMovie = {
                ShareHelper.shareCurrentPage(this, binding.webView, lifecycleScope, prefs.dohEnabled)
            },
            onOpenDownloads = {
                DownloadsDialog.show(this, prefs)
            },
            onDesktopModeChanged = { enabled ->
                binding.webView.settings.userAgentString =
                    if (enabled) DESKTOP_USER_AGENT else mobileUserAgent
                binding.webView.reload()
                Toast.makeText(
                    this,
                    if (enabled) "Desktop Mode ON" else "Mobile Mode ON",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSwitchMirror = {
                val current = activeMirrorUrl.orEmpty()
                val next = if (current.contains("vercel.app")) {
                    BuildConfig.BACKUP_MIRROR
                } else {
                    BuildConfig.PRIMARY_MIRROR
                }
                activeMirrorUrl = next
                binding.webView.loadUrl(next)
                Toast.makeText(this, "Switched to $next", Toast.LENGTH_SHORT).show()
            },
            onClearCache = {
                binding.webView.clearCache(true)
                binding.webView.reload()
                Toast.makeText(this, "Cache cleared", Toast.LENGTH_SHORT).show()
            },
            onCheckUpdates = {
                appUpdater.checkForUpdates(manualCheck = true)
            },
            onJoinTelegram = {
                ExternalLinkHandler.openTelegramLink(this, BuildConfig.TELEGRAM_CHANNEL_URL)
            }
        )
    }

    private fun setupTouchLock() {
        binding.btnFullscreenLock.setOnClickListener {
            setTouchLocked(!isTouchLocked)
        }
    }

    private fun setTouchLocked(locked: Boolean) {
        isTouchLocked = locked
        binding.touchBlockerView.visibility = if (locked) View.VISIBLE else View.GONE
        binding.btnFullscreenLock.setText(if (locked) R.string.unlock_touch else R.string.lock_touch)
        binding.btnFullscreenLock.alpha = if (locked) 0.9f else 0.72f
    }

    private fun setupBiometricLock() {
        binding.btnBiometricUnlock.setOnClickListener {
            promptBiometricUnlock()
        }
        if (prefs.appLockEnabled && !isAppUnlocked) {
            binding.biometricOverlay.visibility = View.VISIBLE
            promptBiometricUnlock()
        } else {
            isAppUnlocked = true
            binding.biometricOverlay.visibility = View.GONE
        }
    }

    private fun promptBiometricUnlock() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val bm = BiometricManager.from(this)
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            isAppUnlocked = true
            binding.biometricOverlay.visibility = View.GONE
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    isAppUnlocked = true
                    binding.biometricOverlay.visibility = View.GONE
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.biometric_title))
            .setSubtitle(getString(R.string.biometric_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (streamChromeClient.isInFullscreen) {
                    if (isTouchLocked) {
                        Toast.makeText(
                            this@MainActivity,
                            R.string.screen_locked_hint,
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                    streamChromeClient.onHideCustomView()
                    return
                }
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                    return
                }
                val now = System.currentTimeMillis()
                if (now - lastBackPressedMs < 2000L) {
                    finish()
                } else {
                    lastBackPressedMs = now
                    Toast.makeText(
                        this@MainActivity,
                        R.string.press_back_again,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })
    }

    private fun setupOfflineRetry() {
        binding.retryButton.setOnClickListener {
            if (networkMonitor.checkCurrentConnectivity()) {
                showOfflineState(false)
                if (activeMirrorUrl == null) {
                    resolveAndLoadMirror()
                } else {
                    binding.webView.reload()
                }
            } else {
                Toast.makeText(this, R.string.offline_title, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun observeConnectivity() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                networkMonitor.isOnline.collect { online ->
                    if (!online) {
                        wasOffline = true
                        showOfflineState(true)
                    } else if (wasOffline) {
                        wasOffline = false
                        showOfflineState(false)
                        if (activeMirrorUrl == null) {
                            resolveAndLoadMirror()
                        } else {
                            binding.webView.reload()
                        }
                    }
                }
            }
        }
    }

    private fun showOfflineState(offline: Boolean) {
        binding.offlineOverlay.visibility = if (offline) View.VISIBLE else View.GONE
        if (offline) {
            binding.loadingOverlay.visibility = View.GONE
        }
    }

    private fun startLoadingAnimation() {
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.07f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.07f)
        logoPulseAnimator = ObjectAnimator.ofPropertyValuesHolder(binding.loadingLogo, scaleX, scaleY).apply {
            duration = 950L
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    private fun hideLoadingOverlaySmoothly() {
        if (binding.loadingOverlay.visibility != View.VISIBLE) return
        logoPulseAnimator?.cancel()
        binding.loadingOverlay.animate()
            .alpha(0f)
            .setDuration(240L)
            .withEndAction {
                binding.loadingOverlay.visibility = View.GONE
                binding.loadingOverlay.alpha = 1f
            }
            .start()
    }

    private fun resolveAndLoadMirror() {
        if (isResolvingMirror) return
        isResolvingMirror = true

        binding.loadingOverlay.visibility = View.VISIBLE
        binding.loadingOverlay.alpha = 1f
        binding.loadingStatusText.setText(R.string.loading_checking_mirror)

        // Start loading cached/primary mirror immediately instead of blocking 3-6s on health checks
        val fastMirror = prefs.lastHealthyMirror.ifBlank { BuildConfig.PRIMARY_MIRROR }
        val initialTarget = pendingDeepLinkUrl ?: fastMirror
        if (activeMirrorUrl == null && networkMonitor.checkCurrentConnectivity()) {
            activeMirrorUrl = fastMirror
            binding.webView.loadUrl(initialTarget)
        }

        lifecycleScope.launch {
            val resolution = MirrorResolver.resolveBestMirror(useDoh = prefs.dohEnabled)
            appHosts = appHosts + resolution.knownHosts
            isResolvingMirror = false

            if (resolution.isHealthy) {
                prefs.lastHealthyMirror = resolution.selectedUrl
            }

            // Only reload if the resolved healthy mirror differs from what we started loading
            if (activeMirrorUrl != resolution.selectedUrl) {
                activeMirrorUrl = resolution.selectedUrl
                val targetUrl = pendingDeepLinkUrl?.also { pendingDeepLinkUrl = null }
                    ?: resolution.selectedUrl
                if (networkMonitor.checkCurrentConnectivity()) {
                    binding.webView.loadUrl(targetUrl)
                } else {
                    showOfflineState(true)
                }
            } else {
                pendingDeepLinkUrl = null
            }
        }
    }

    private fun extractDeepLinkUrl(intent: Intent?): String? {
        val data: Uri = intent?.data ?: return null
        return when (data.scheme?.lowercase()) {
            "https", "http" -> data.toString()
            "akmovieverse" -> {
                val base = (activeMirrorUrl ?: BuildConfig.PRIMARY_MIRROR).trimEnd('/')
                val path = buildString {
                    if (!data.host.isNullOrBlank()) append("/${data.host}")
                    if (!data.path.isNullOrBlank()) append(data.path)
                    if (!data.query.isNullOrBlank()) append("?${data.query}")
                }
                "$base$path"
            }
            else -> null
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

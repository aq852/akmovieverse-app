package com.akmovieverse.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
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
import com.akmovieverse.app.update.AppUpdater
import com.akmovieverse.app.webview.ExternalLinkHandler
import com.akmovieverse.app.webview.StreamWebChromeClient
import com.akmovieverse.app.webview.StreamWebViewClient
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var appUpdater: AppUpdater
    private lateinit var streamChromeClient: StreamWebChromeClient

    private var appHosts: Set<String> = setOf(
        "akmovieverse.vercel.app",
        "aonestream.netlify.app"
    )
    private var activeMirrorUrl: String? = null
    private var wasOffline = false
    private var isResolvingMirror = false
    private var lastBackPressedMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupSystemBarInsets()
        networkMonitor = NetworkMonitor(this)
        appUpdater = AppUpdater(this, lifecycleScope)

        setupSwipeRefresh()
        setupWebView()
        setupBackNavigation()
        setupOfflineRetry()
        observeConnectivity()

        if (networkMonitor.checkCurrentConnectivity()) {
            resolveAndLoadMirror()
            appUpdater.checkForUpdates()
        } else {
            showOfflineState(true)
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
        binding.webView.onPause()
        super.onPause()
    }

    override fun onStop() {
        networkMonitor.stop()
        super.onStop()
    }

    override fun onDestroy() {
        binding.webView.apply {
            stopLoading()
            destroy()
        }
        super.onDestroy()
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
            // Remove "; wv" token so strict video embeds treat it as standard mobile Chrome
            userAgentString = userAgentString.replace("; wv)", ")")
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        streamChromeClient = StreamWebChromeClient(
            activity = this,
            fullscreenContainer = binding.fullscreenContainer,
            contentContainer = binding.contentContainer,
            appHostsProvider = { appHosts },
            onProgressChangedCallback = { progress ->
                if (progress in 1..99) {
                    binding.pageProgressBar.visibility = View.VISIBLE
                    binding.pageProgressBar.progress = progress
                } else {
                    binding.pageProgressBar.visibility = View.GONE
                }
            }
        )

        webView.webChromeClient = streamChromeClient
        webView.webViewClient = StreamWebViewClient(
            context = this,
            appHostsProvider = { appHosts },
            onPageStartedCallback = {
                binding.pageProgressBar.visibility = View.VISIBLE
            },
            onPageFinishedCallback = {
                binding.swipeRefresh.isRefreshing = false
                binding.pageProgressBar.visibility = View.GONE
                binding.loadingOverlay.visibility = View.GONE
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

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (streamChromeClient.isInFullscreen) {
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

    private fun resolveAndLoadMirror() {
        if (isResolvingMirror) return
        isResolvingMirror = true

        binding.loadingOverlay.visibility = View.VISIBLE
        binding.loadingStatusText.setText(R.string.loading_checking_mirror)

        lifecycleScope.launch {
            val resolution = MirrorResolver.resolveBestMirror()
            appHosts = appHosts + resolution.knownHosts
            activeMirrorUrl = resolution.selectedUrl
            isResolvingMirror = false

            if (networkMonitor.checkCurrentConnectivity()) {
                binding.webView.loadUrl(resolution.selectedUrl)
            } else {
                showOfflineState(true)
            }
        }
    }
}

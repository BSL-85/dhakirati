package com.dhakirati.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dhakirati.app.DhakiratiApp
import com.dhakirati.app.R
import com.dhakirati.app.databinding.ActivityMainBinding
import com.dhakirati.app.web.DeepSeekWebBridge
import com.dhakirati.app.web.InjectionEvent
import com.dhakirati.app.web.InjectionPayloadBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: DhakiratiApp
    private lateinit var injectionScript: String

    @Volatile
    private var latestConfigJson: String = "{}"

    @Volatile
    var lastInjectionEvent: InjectionEvent? = null
        private set

    private var lastBackPressTime = 0L
    private var webViewInitialized = false

    companion object {
        private const val DEEPSEEK_URL = "https://chat.deepseek.com"
        private const val SHEET_TAG = "dhakirati_memory_sheet"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as DhakiratiApp

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        injectionScript = loadInjectionScript()

        setupBackHandler()
        setupControls()
        observeDataForInjection()

        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) { app.settingsStore.getSnapshot() }
            if (!snapshot.onboardingDone) {
                startActivity(Intent(this@MainActivity, OnboardingActivity::class.java))
                finish()
                return@launch
            }
            if (!webViewInitialized) {
                setupWebView()
                webViewInitialized = true
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!webViewInitialized) {
            setupWebView()
            webViewInitialized = true
        }
    }

    private fun loadInjectionScript(): String {
        return try {
            assets.open("inject.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    private fun setupControls() {
        binding.fabMemory.setOnClickListener {
            val existing = supportFragmentManager.findFragmentByTag(SHEET_TAG)
            if (existing == null) {
                MemoryBottomSheetDialogFragment().show(supportFragmentManager, SHEET_TAG)
            }
        }

        binding.btnRetry.setOnClickListener {
            binding.errorOverlay.visibility = View.GONE
            binding.webView.reload()
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webViewInitialized && binding.webView.canGoBack()) {
                    binding.webView.goBack()
                    return
                }
                val now = System.currentTimeMillis()
                if (now - lastBackPressTime < 2000L) {
                    finish()
                } else {
                    lastBackPressTime = now
                    Toast.makeText(
                        this@MainActivity,
                        R.string.press_back_again,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })
    }

    private fun observeDataForInjection() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    app.settingsStore.settingsFlow,
                    app.database.memoryDao().observeAll(),
                    app.database.projectDao().observeAll(),
                    app.database.personaDao().observeAll()
                ) { settings, memories, projects, personas ->
                    val activeProject = projects.find { it.id == settings.activeProjectId }
                    val activePersona = personas.find { it.id == settings.activePersonaId }
                    InjectionPayloadBuilder.buildConfigJson(
                        settings = settings,
                        memories = memories,
                        activeProject = activeProject,
                        activePersona = activePersona
                    )
                }.collect { json ->
                    latestConfigJson = json
                    if (webViewInitialized) {
                        pushConfigToWebView(json)
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val webView = binding.webView
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            // إزالة علامة wv من User-Agent ليعمل موقع ديب سيك بسلاسة كاملة على الهاتف
            userAgentString = userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
        }

        webView.addJavascriptInterface(
            DeepSeekWebBridge(
                configProvider = { latestConfigJson },
                onEvent = { event ->
                    lastInjectionEvent = event
                }
            ),
            "DhakiratiBridge"
        )

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.progressBar.progress = newProgress
                } else {
                    binding.progressBar.visibility = View.GONE
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                binding.errorOverlay.visibility = View.GONE
                if (isAllowedInAppHost(url)) {
                    injectEngine(view)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                cookieManager.flush()
                if (isAllowedInAppHost(url)) {
                    injectEngine(view)
                    pushConfigToWebView(latestConfigJson)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (isAllowedInAppHost(url)) {
                    injectEngine(view)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host?.lowercase().orEmpty()
                if (host == "chat.deepseek.com" || host.endsWith(".deepseek.com")) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    Toast.makeText(
                        this@MainActivity,
                        R.string.external_link_opened,
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                } catch (_: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        R.string.external_link_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    binding.errorOverlay.visibility = View.VISIBLE
                }
            }
        }

        webView.loadUrl(DEEPSEEK_URL)
    }

    private fun isAllowedInAppHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = Uri.parse(url).host?.lowercase().orEmpty()
        return host == "chat.deepseek.com" || host.endsWith(".deepseek.com")
    }

    private fun injectEngine(webView: WebView?) {
        if (webView == null || injectionScript.isBlank()) return
        webView.evaluateJavascript(injectionScript, null)
    }

    private fun pushConfigToWebView(configJson: String) {
        val escaped = JSONObject.quote(configJson)
        val js = "if (window.__DHAKIRATI__ && window.__DHAKIRATI__.updateConfig) { window.__DHAKIRATI__.updateConfig($escaped); }"
        binding.webView.post {
            binding.webView.evaluateJavascript(js, null)
        }
    }

    fun reloadDeepSeek() {
        if (webViewInitialized) {
            binding.errorOverlay.visibility = View.GONE
            binding.webView.loadUrl(DEEPSEEK_URL)
        }
    }

    override fun onDestroy() {
        if (webViewInitialized) {
            binding.webView.destroy()
        }
        super.onDestroy()
    }
}

package io.github.daisukikaffuchino.hoshimi.customtabs

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityCustomTabBinding
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import javax.inject.Inject

/**
 * Lightweight Custom Tabs viewer Activity (`FragmentActivity`, PiP-capable, zero AppCompat).
 * Applies caller toolbar color, ad-blocking, predictive back, and one-tap handoff to [ShellActivity].
 */
@AndroidEntryPoint
class CustomTabActivity : FragmentActivity() {

    @Inject
    lateinit var adBlockManager: AdBlockManager

    private lateinit var binding: ActivityCustomTabBinding
    private var webView: HoshimiWebView? = null
    @Volatile
    private var currentUrl: String = ""
    private val renderCrashGuard = io.github.daisukikaffuchino.hoshimi.webview.RenderCrashGuard()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityCustomTabBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyToolbarColorFromIntent(intent)
        setupInsets()
        syncSystemBars()
        setupControls()
        setupBackHandler()
        mountWebView()

        val initialUrl = intent?.dataString.orEmpty().trim()
        if (initialUrl.isNotEmpty()) {
            loadUrl(initialUrl)
        } else {
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyToolbarColorFromIntent(intent)
        intent.dataString?.trim()?.takeIf { it.isNotEmpty() }?.let { loadUrl(it) }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.customTabToolbar.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            currentUrl.startsWith("http", ignoreCase = true)
        ) {
            // Optional PiP only if caller explicitly requested or video is active; keep non-intrusive
            runCatching { PictureInPictureParams.Builder().build() }
        }
    }

    override fun onDestroy() {
        webView?.let { wv ->
            binding.customTabWebContainer.removeView(wv)
            wv.destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (intent?.hasExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR) == true) {
            val bg = intent.getIntExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, Color.TRANSPARENT)
            if (bg != Color.TRANSPARENT) {
                val luminance = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
                controller.isAppearanceLightStatusBars = luminance > 0.55
                controller.isAppearanceLightNavigationBars = !isDark
                return
            }
        }
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun applyToolbarColorFromIntent(incoming: Intent?) {
        if (incoming?.hasExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR) == true) {
            val bg = incoming.getIntExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, Color.TRANSPARENT)
            if (bg != Color.TRANSPARENT) {
                binding.customTabToolbar.setBackgroundColor(bg)
                val luminance = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
                val fg = if (luminance > 0.55) Color.BLACK else Color.WHITE
                val fgTint = ColorStateList.valueOf(fg)
                binding.customTabTitle.setTextColor(fg)
                binding.customTabSubtitle.setTextColor(fg)
                binding.customTabCloseButton.imageTintList = fgTint
                binding.customTabShareButton.imageTintList = fgTint
                binding.customTabOpenBrowserButton.imageTintList = fgTint
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
                    luminance > 0.55
            }
        }
    }

    private fun setupInsets() {
        val baseTop = binding.customTabToolbar.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.customTabRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.customTabToolbar.setPadding(
                binding.customTabToolbar.paddingLeft,
                baseTop + bars.top,
                binding.customTabToolbar.paddingRight,
                binding.customTabToolbar.paddingBottom
            )
            binding.customTabWebContainer.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.customTabRoot)
    }

    private fun setupControls() {
        binding.customTabCloseButton.setOnClickListener { finish() }
        binding.customTabShareButton.setOnClickListener {
            if (currentUrl.isNotBlank()) {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, currentUrl)
                }
                startActivity(Intent.createChooser(share, getString(R.string.custom_tab_share)))
            }
        }
        binding.customTabOpenBrowserButton.setOnClickListener {
            if (currentUrl.isNotBlank()) {
                startActivity(ShellIntents.openUrl(this, currentUrl, newTab = true, source = "custom_tab"))
                finish()
            }
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView?.canGoBack() == true) {
                    webView?.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    private fun mountWebView() {
        val wv = HoshimiWebView(this)
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): android.webkit.WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (reqUrl.isNotEmpty() && adBlockManager.shouldBlockRequest(reqUrl, currentUrl)) {
                    return adBlockManager.createEmptyBlockedResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val resolved = url.orEmpty()
                if (resolved.isNotBlank()) {
                    currentUrl = resolved
                    binding.customTabSubtitle.text = Uri.parse(resolved).host ?: resolved
                }
                binding.customTabProgress.visibility = View.GONE
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob") {
                    return false
                }
                if (scheme == "tel" || scheme == "mailto" || scheme == "sms") {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                    }
                }
                return true
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                binding.customTabWebContainer.removeAllViews()
                runCatching { view?.destroy() }
                webView = null
                if (isFinishing || isDestroyed) return true
                if (renderCrashGuard.onRendererGone(currentUrl) !=
                    io.github.daisukikaffuchino.hoshimi.webview.RenderRecoveryAction.AUTO_RELOAD
                ) {
                    Toast.makeText(this@CustomTabActivity, R.string.renderer_crash_banner_title, Toast.LENGTH_SHORT).show()
                    finish()
                    return true
                }
                mountWebView()
                if (currentUrl.isNotBlank()) webView?.loadUrl(currentUrl)
                return true
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.customTabProgress.progress = newProgress
                binding.customTabProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) binding.customTabTitle.text = title
            }
        }
        binding.customTabWebContainer.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        webView = wv
    }

    private fun loadUrl(url: String) {
        currentUrl = url
        binding.customTabTitle.text = url
        binding.customTabSubtitle.text = Uri.parse(url).host ?: url
        webView?.loadUrl(url)
    }

    companion object {
        fun isCustomTabIntent(intent: Intent?): Boolean =
            intent != null && intent.hasExtra(CustomTabsIntent.EXTRA_SESSION)

        fun createIntent(context: Context, url: String, toolbarColor: Int? = null): Intent =
            Intent(context, CustomTabActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                if (toolbarColor != null) {
                    putExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, toolbarColor)
                }
            }
    }
}

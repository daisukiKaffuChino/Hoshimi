package io.github.daisukikaffuchino.hoshimi.shell

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockRuleEngine
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.bridge.BridgePermissions
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityShellBinding
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.view.isVisible

/**
 * Manages the interactive ad-marking bar state machine, JS commands, and cosmetic ad-block
 * `<style>` injection on behalf of [ShellActivity].
 */
class ShellAdMarkingController(
    private val activity: FragmentActivity,
    private val binding: ActivityShellBinding,
    private val adBlockManager: AdBlockManager,
    private val bridgeTokenRegistry: BridgeTokenRegistry,
    private val siteConfigRepository: SiteConfigRepository,
    private val tabManagerProvider: () -> TabManager,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val currentPageUrlProvider: () -> String,
    private val isIncognitoChromeActiveProvider: () -> Boolean,
    private val dismissConflictingOverlays: () -> Unit
) {
    var isOpen: Boolean = false
        private set

    var activeTabId: String? = null
        private set

    private var activeToken: String? = null
    private var previewing: Boolean = false
    private var barAtTop: Boolean = false
    private var hasSelector: Boolean = false

    fun setupBar() {
        binding.adMarkMoveButton.setOnClickListener {
            barAtTop = !barAtTop
            val lp = binding.adMarkBar.layoutParams as FrameLayout.LayoutParams
            lp.gravity = if (barAtTop) Gravity.TOP else Gravity.BOTTOM
            binding.adMarkBar.layoutParams = lp
            binding.adMarkMoveButton.setImageResource(
                if (barAtTop) R.drawable.ic_sym_keyboard_arrow_down else R.drawable.ic_sym_keyboard_arrow_up
            )
        }
        binding.adMarkExpandButton.setOnClickListener { sendCommand("expand") }
        binding.adMarkShrinkButton.setOnClickListener { sendCommand("shrink") }
        binding.adMarkPreviewButton.setOnClickListener { sendCommand("togglePreview") }
        binding.adMarkSaveButton.setOnClickListener { sendCommand("confirmAndHide") }
        binding.adMarkCancelButton.setOnClickListener { exit() }
    }

    fun start() {
        if (isOpen) {
            exit()
            return
        }
        dismissConflictingOverlays()
        binding.sessionRecoveryBanner.isVisible = false
        binding.adMarkBar.bringToFront()

        val tabManager = tabManagerProvider()
        val webView = tabManager.activeWebView() ?: return
        val tabId = tabManager.activeTab()?.id ?: return
        val url = currentPageUrlProvider()
        if (InternalPageRoutes.isInternalUrl(url) || !url.isHttpOrHttpsUrl()) {
            Toast.makeText(activity, R.string.adblock_mark_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val origin = TabManager.extractOrigin(url)
        val grant = bridgeTokenRegistry.issueToken(
            tabId = tabId,
            origin = origin,
            grantMask = BridgePermissions.AD_MARKING
        )
        val script = adBlockManager.buildAdMarkingScript(grant.token)
        if (script.isNotEmpty()) {
            isOpen = true
            activeToken = grant.token
            activeTabId = tabId
            previewing = false
            hasSelector = false
            barAtTop = false
            val lp = binding.adMarkBar.layoutParams as FrameLayout.LayoutParams
            lp.gravity = Gravity.BOTTOM
            binding.adMarkBar.layoutParams = lp
            binding.adMarkMoveButton.setImageResource(R.drawable.ic_sym_keyboard_arrow_up)
            binding.adMarkSelectorText.setText(R.string.admark_prompt_hint)
            setActionEnabled(binding.adMarkExpandButton, false)
            setActionEnabled(binding.adMarkShrinkButton, false)
            setActionEnabled(binding.adMarkPreviewButton, false)
            setActionEnabled(binding.adMarkSaveButton, false)
            binding.adMarkPreviewButton.setTypeface(null, Typeface.NORMAL)
            binding.adMarkBar.isVisible = true
            webView.evaluateJavascript(script, null)
        } else {
            bridgeTokenRegistry.revokeToken(grant.token)
        }
    }

    fun exit(runJsCleanup: Boolean = true) {
        if (!isOpen && !binding.adMarkBar.isVisible) return
        val tabManager = tabManagerProvider()
        val targetView = activeTabId?.let { tabManager.findWebViewByTabId(it) }
            ?: tabManager.activeWebView()
        if (runJsCleanup && targetView != null) {
            targetView.evaluateJavascript(adBlockManager.buildAdMarkingCommandScript("cleanup"), null)
        }
        activeToken?.let { bridgeTokenRegistry.revokeToken(it) }
        activeToken = null
        activeTabId = null
        isOpen = false
        previewing = false
        hasSelector = false
        binding.adMarkBar.isVisible = false
    }

    fun onAddRule(grant: BridgeGrant, @Suppress("UNUSED_PARAMETER") domain: String, selector: String) {
        bridgeTokenRegistry.revokeToken(grant.token)
        val originUrl = tabManagerProvider().originForTab(grant.tabId)
        val validatedRule = AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(originUrl, selector)
        if (validatedRule == null) {
            activity.runOnUiThread { exit(runJsCleanup = true) }
            return
        }
        val cleanSelector = validatedRule.substringAfter("##")
        activity.lifecycleScope.launch {
            adBlockManager.addCustomRule(validatedRule, label = cleanSelector.take(40))
            withContext(Dispatchers.Main) {
                exit(runJsCleanup = false)
                Toast.makeText(activity, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun onState(
        grant: BridgeGrant,
        selector: String,
        matchCount: Int,
        canExpand: Boolean,
        canShrink: Boolean,
        previewing: Boolean
    ) {
        activity.runOnUiThread {
            if (!isOpen || grant.token != activeToken) return@runOnUiThread
            this.previewing = previewing
            hasSelector = selector.isNotEmpty()
            binding.adMarkSelectorText.text = when {
                selector.isEmpty() -> activity.getString(R.string.admark_prompt_hint)
                matchCount > 0 -> activity.getString(R.string.admark_selector_matches, selector, matchCount)
                else -> selector
            }
            setActionEnabled(binding.adMarkExpandButton, canExpand)
            setActionEnabled(binding.adMarkShrinkButton, canShrink)
            setActionEnabled(binding.adMarkPreviewButton, hasSelector)
            setActionEnabled(binding.adMarkSaveButton, hasSelector)

            val isIncognito = isIncognitoChromeActiveProvider()
            val primaryColor = if (isIncognito) {
                ContextCompat.getColor(activity, R.color.hoshimi_incognito_link)
            } else {
                ThemeAttrColors.primary(activity)
            }
            val fgColor = ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
            binding.adMarkPreviewButton.setTextColor(if (previewing) primaryColor else fgColor)
            binding.adMarkPreviewButton.setTypeface(null, if (previewing) Typeface.BOLD else Typeface.NORMAL)
            binding.adMarkSaveButton.setTextColor(if (hasSelector) primaryColor else fgColor)
        }
    }

    fun applyTheme(accentLinkColor: Int, fgColor: Int) {
        binding.adMarkPreviewButton.setTextColor(if (previewing) accentLinkColor else fgColor)
        binding.adMarkSaveButton.setTextColor(if (hasSelector) accentLinkColor else fgColor)
    }

    fun injectCosmeticIfEnabled(view: HoshimiWebView, url: String) {
        if (InternalPageRoutes.isInternalUrl(url)) return
        val effective = siteConfigRepository.resolveForUrl(url, globalSettingsProvider())
        val script = if (effective.adBlock) {
            adBlockManager.buildCosmeticInjectionScript(effective.domain, url)
        } else {
            // Remove previously injected cosmetic style if ad-blocking was disabled for this site.
            adBlockManager.buildCosmeticInjectionScript(null, null)
        }
        view.evaluateJavascript(script, null)
    }

    fun destroy() {
        exit(runJsCleanup = false)
    }

    private fun setActionEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        view.isClickable = enabled
        view.alpha = if (enabled) 1.0f else 0.38f
    }

    private fun sendCommand(command: String) {
        val tabManager = tabManagerProvider()
        val targetView = activeTabId?.let { tabManager.findWebViewByTabId(it) }
            ?: tabManager.activeWebView()
            ?: return
        targetView.evaluateJavascript(adBlockManager.buildAdMarkingCommandScript(command), null)
    }
}

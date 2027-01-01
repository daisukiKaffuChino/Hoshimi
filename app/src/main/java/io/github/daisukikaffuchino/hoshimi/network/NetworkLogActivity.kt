package io.github.daisukikaffuchino.hoshimi.network

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockResourceType
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityNetworkLogBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemNetworkLogBinding
import io.github.daisukikaffuchino.hoshimi.download.DownloadCoordinator
import io.github.daisukikaffuchino.hoshimi.download.DownloadSnackbarHelper
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Per-tab network resource log inspector with filtering and quick rule/action menu.
 */
@AndroidEntryPoint
class NetworkLogActivity : FragmentActivity() {

    @Inject
    lateinit var networkLogStore: NetworkLogStore

    @Inject
    lateinit var adBlockManager: AdBlockManager

    @Inject
    lateinit var downloadCoordinator: DownloadCoordinator

    @Inject
    lateinit var eventBus: BrowserEventBus

    private lateinit var binding: ActivityNetworkLogBinding
    private lateinit var adapter: NetworkLogAdapter
    private var tabId: String = ""
    private var pageUrl: String = ""
    private var isIncognito: Boolean = false
    private var allEntries: List<NetworkLogEntry> = emptyList()
    private var activeFilter: Filter = Filter.ALL

    private enum class Filter {
        ALL, BLOCKED, SCRIPT, IMAGE, CSS, XHR, MEDIA, OTHER
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNetworkLogBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        tabId = intent.getStringExtra(EXTRA_TAB_ID).orEmpty()
        pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()
        isIncognito = intent.getBooleanExtra(EXTRA_IS_INCOGNITO, false)

        setupInsets()
        setupRecycler()
        setupFilters()

        binding.networkLogBackButton.setOnClickListener { finish() }
        binding.networkLogClearButton.setOnClickListener {
            if (tabId.isNotEmpty()) {
                networkLogStore.clearForTab(tabId)
                refreshEntries()
                Toast.makeText(this, R.string.network_log_cleared_toast, Toast.LENGTH_SHORT).show()
            }
        }

        refreshEntries()
    }

    private fun setupInsets() {
        val baseTop = binding.networkLogToolbar.paddingTop
        val baseBottom = binding.networkLogRecycler.paddingBottom
        val baseLeft = binding.networkLogRoot.paddingLeft
        val baseRight = binding.networkLogRoot.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(binding.networkLogRoot) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(baseLeft + bars.left, view.paddingTop, baseRight + bars.right, view.paddingBottom)
            binding.networkLogToolbar.setPadding(
                binding.networkLogToolbar.paddingLeft,
                baseTop + bars.top,
                binding.networkLogToolbar.paddingRight,
                binding.networkLogToolbar.paddingBottom
            )
            binding.networkLogRecycler.setPadding(
                binding.networkLogRecycler.paddingLeft,
                binding.networkLogRecycler.paddingTop,
                binding.networkLogRecycler.paddingRight,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.networkLogRoot)
    }

    private fun setupRecycler() {
        adapter = NetworkLogAdapter(onItemAction = ::showEntryActionsDialog)
        val lm = LinearLayoutManager(this)
        binding.networkLogRecycler.layoutManager = lm
        binding.networkLogRecycler.adapter = adapter
        binding.networkLogRecycler.addItemDecoration(DividerItemDecoration(this, lm.orientation))
    }

    private fun setupFilters() {
        binding.networkLogFilterGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            activeFilter = when (checkedIds.firstOrNull()) {
                R.id.chipBlocked -> Filter.BLOCKED
                R.id.chipScript -> Filter.SCRIPT
                R.id.chipImage -> Filter.IMAGE
                R.id.chipCss -> Filter.CSS
                R.id.chipXhr -> Filter.XHR
                R.id.chipMedia -> Filter.MEDIA
                R.id.chipOther -> Filter.OTHER
                else -> Filter.ALL
            }
            applyFilter()
        }
    }

    private fun refreshEntries() {
        allEntries = if (tabId.isNotEmpty()) networkLogStore.getForTab(tabId) else emptyList()
        applyFilter()
    }

    private fun applyFilter() {
        val filtered = allEntries.filter { entry ->
            when (activeFilter) {
                Filter.ALL -> true
                Filter.BLOCKED -> entry.blocked
                Filter.SCRIPT -> entry.resourceType == AdBlockResourceType.SCRIPT
                Filter.IMAGE -> entry.resourceType == AdBlockResourceType.IMAGE
                Filter.CSS -> entry.resourceType == AdBlockResourceType.STYLESHEET
                Filter.XHR -> entry.resourceType == AdBlockResourceType.XMLHTTPREQUEST
                Filter.MEDIA -> entry.resourceType == AdBlockResourceType.MEDIA
                Filter.OTHER -> entry.resourceType !in KNOWN_CHIP_TYPES
            }
        }
        adapter.submitList(filtered)
        binding.networkLogEmptyView.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.networkLogSubtitle.text = "${filtered.size} / ${allEntries.size}"
    }

    private fun showEntryActionsDialog(entry: NetworkLogEntry) {
        val host = SiteSettingsResolver.extractDomain(entry.url)
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (entry.blocked) {
            if (!host.isNullOrBlank()) {
                actions += getString(R.string.network_log_action_allow_domain) to {
                    val rule = "@@||$host^"
                    lifecycleScope.launch {
                        adBlockManager.addCustomRule(rule, host)
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        Toast.makeText(
                            this@NetworkLogActivity,
                            getString(R.string.network_log_allowed_toast, host),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            actions += getString(R.string.network_log_action_allow_url) to {
                val rule = "@@|${entry.url}"
                lifecycleScope.launch {
                    adBlockManager.addCustomRule(rule, entry.url.take(48))
                    eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                    Toast.makeText(
                        this@NetworkLogActivity,
                        getString(R.string.network_log_allowed_toast, entry.url.take(48)),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else {
            if (!host.isNullOrBlank()) {
                actions += getString(R.string.network_log_action_block_domain) to {
                    lifecycleScope.launch {
                        adBlockManager.addCustomRule("||$host^", host)
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        Toast.makeText(
                            this@NetworkLogActivity,
                            getString(R.string.network_log_blocked_domain_toast, host),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            actions += getString(R.string.network_log_action_block_url) to {
                lifecycleScope.launch {
                    adBlockManager.addCustomRule(entry.url, entry.url.take(48))
                    eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                    Toast.makeText(
                        this@NetworkLogActivity,
                        R.string.network_log_blocked_url_toast,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        actions += getString(R.string.network_log_action_open_tab) to {
            startActivity(ShellIntents.openUrl(this, entry.url, newTab = true, incognito = isIncognito))
            finish()
        }
        actions += getString(R.string.network_log_action_download) to {
            val headers = if (pageUrl.startsWith("http", ignoreCase = true)) {
                mapOf("Referer" to pageUrl)
            } else {
                emptyMap()
            }
            lifecycleScope.launch {
                downloadCoordinator.enqueue(url = entry.url, headers = headers)
                DownloadSnackbarHelper.showDownloadStarted(this@NetworkLogActivity)
            }
        }
        actions += getString(R.string.network_log_action_copy) to {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("url", entry.url))
            Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
        }
        actions += getString(R.string.network_log_action_share) to {
            SafeSystemLaunch.shareTextSafely(this, entry.url, getString(R.string.menu_share_short))
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(host ?: getString(R.string.toolbox_network_log))
            .setItems(actions.map { it.first }.toTypedArray()) { _, which ->
                actions[which].second()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private class NetworkLogAdapter(
        private val onItemAction: (NetworkLogEntry) -> Unit
    ) : ListAdapter<NetworkLogEntry, NetworkLogAdapter.Holder>(DIFF) {

        private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(ItemNetworkLogBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class Holder(private val b: ItemNetworkLogBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: NetworkLogEntry) {
                val ctx = b.root.context
                val density = ctx.resources.displayMetrics.density
                b.logTime.text = synchronized(timeFormat) { timeFormat.format(Date(item.timestampMs)) }

                val statusBg = ContextCompat.getColor(
                    ctx,
                    if (item.blocked) R.color.md_theme_errorContainer else R.color.md_theme_secondaryContainer
                )
                val statusFg = ContextCompat.getColor(
                    ctx,
                    if (item.blocked) R.color.md_theme_onErrorContainer else R.color.md_theme_onSecondaryContainer
                )
                b.logStatusBadge.setText(
                    if (item.blocked) R.string.network_log_badge_blocked else R.string.network_log_badge_loaded
                )
                b.logStatusBadge.setTextColor(statusFg)
                b.logStatusBadge.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4f * density
                    setColor(statusBg)
                }

                b.logTypeBadge.text = NetworkLogStore.badgeLabel(
                    resourceType = item.resourceType,
                    extension = item.extension,
                    isMainFrame = item.isMainFrame
                )
                b.logTypeBadge.setTextColor(ThemeAttrColors.onPrimaryContainer(ctx))
                b.logTypeBadge.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4f * density
                    setColor(ThemeAttrColors.primaryContainer(ctx))
                }

                b.logUrl.text = item.url
                b.root.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onItemAction(getItem(pos))
                    }
                }
                b.root.setOnLongClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onItemAction(getItem(pos))
                        true
                    } else {
                        false
                    }
                }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<NetworkLogEntry>() {
                override fun areItemsTheSame(oldItem: NetworkLogEntry, newItem: NetworkLogEntry): Boolean =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: NetworkLogEntry, newItem: NetworkLogEntry): Boolean =
                    oldItem == newItem
            }
        }
    }

    companion object {
        private const val EXTRA_TAB_ID = "extra_tab_id"
        private const val EXTRA_PAGE_URL = "extra_page_url"
        private const val EXTRA_IS_INCOGNITO = "extra_is_incognito"

        private val KNOWN_CHIP_TYPES = setOf(
            AdBlockResourceType.SCRIPT,
            AdBlockResourceType.IMAGE,
            AdBlockResourceType.STYLESHEET,
            AdBlockResourceType.XMLHTTPREQUEST,
            AdBlockResourceType.MEDIA
        )

        fun createIntent(
            context: Context,
            tabId: String,
            pageUrl: String,
            isIncognito: Boolean
        ): Intent = Intent(context, NetworkLogActivity::class.java).apply {
            putExtra(EXTRA_TAB_ID, tabId)
            putExtra(EXTRA_PAGE_URL, pageUrl)
            putExtra(EXTRA_IS_INCOGNITO, isIncognito)
        }
    }
}

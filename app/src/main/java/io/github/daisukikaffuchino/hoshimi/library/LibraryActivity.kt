package io.github.daisukikaffuchino.hoshimi.library

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayoutMediator
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityLibraryBinding

/**
 * `FragmentActivity` + `ViewPager2` + Material 3 `TabLayout` host for Bookmarks (page 0) and History (page 1).
 */
@AndroidEntryPoint
class LibraryActivity : FragmentActivity() {

    private lateinit var binding: ActivityLibraryBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        syncSystemBars()
        setupPager(initialPage = intent.getIntExtra(EXTRA_INITIAL_PAGE, PAGE_BOOKMARKS))
        setupBackDispatcher()
    }

    private fun setupInsets() {
        val baseHeaderTop = binding.libraryHeader.paddingTop
        val baseRootBottom = binding.libraryRoot.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.libraryRoot) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.libraryHeader.setPadding(
                binding.libraryHeader.paddingLeft,
                baseHeaderTop + bars.top,
                binding.libraryHeader.paddingRight,
                binding.libraryHeader.paddingBottom
            )
            view.setPadding(
                bars.left,
                view.paddingTop,
                bars.right,
                baseRootBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.libraryRoot)
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun setupPager(initialPage: Int) {
        binding.libraryViewPager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = 2
            override fun createFragment(position: Int): Fragment = when (position) {
                PAGE_HISTORY -> HistoryFragment.newInstance(intent.getStringExtra(EXTRA_HISTORY_QUERY))
                else -> BookmarksFragment()
            }
        }

        TabLayoutMediator(binding.libraryTabLayout, binding.libraryViewPager) { tab, position ->
            tab.text = getString(
                if (position == PAGE_HISTORY) R.string.library_tab_history else R.string.library_tab_bookmarks
            )
        }.attach()

        binding.libraryBackButton.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        val clamped = initialPage.coerceIn(PAGE_BOOKMARKS, PAGE_HISTORY)
        binding.libraryViewPager.setCurrentItem(clamped, false)
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (binding.libraryViewPager.currentItem == PAGE_BOOKMARKS) {
                        val bookmarksFragment = supportFragmentManager.fragments
                            .filterIsInstance<BookmarksFragment>()
                            .firstOrNull()
                        if (bookmarksFragment?.exitSelectionModeIfActive() == true) return
                        if (bookmarksFragment?.navigateUpFolder() == true) return
                    } else {
                        val historyFragment = supportFragmentManager.fragments
                            .filterIsInstance<HistoryFragment>()
                            .firstOrNull()
                        if (historyFragment?.exitSelectionModeIfActive() == true) return
                    }
                    finish()
                }
            }
        )
    }

    companion object {
        const val PAGE_BOOKMARKS = 0
        const val PAGE_HISTORY = 1
        private const val EXTRA_INITIAL_PAGE = "extra_initial_page"
        private const val EXTRA_HISTORY_QUERY = "extra_history_query"

        fun createIntent(
            context: Context,
            initialPage: Int = PAGE_BOOKMARKS,
            initialHistoryQuery: String? = null
        ): Intent = Intent(context, LibraryActivity::class.java).apply {
            putExtra(EXTRA_INITIAL_PAGE, initialPage)
            if (!initialHistoryQuery.isNullOrBlank()) {
                putExtra(EXTRA_HISTORY_QUERY, initialHistoryQuery)
            }
        }
    }
}

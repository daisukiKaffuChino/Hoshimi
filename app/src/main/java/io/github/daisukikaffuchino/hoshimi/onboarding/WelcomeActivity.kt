package io.github.daisukikaffuchino.hoshimi.onboarding

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.HoshimiApplication
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityWelcomeBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ViewWelcomeIntroBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ViewWelcomePermissionsBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ViewWelcomeThemeBinding
import io.github.daisukikaffuchino.hoshimi.legal.LegalDocuments
import io.github.daisukikaffuchino.hoshimi.shell.ShellActivity
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.NipponColor
import io.github.daisukikaffuchino.hoshimi.ui.NipponSpecimenHeroBinder
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Editorial 3-step first-launch welcome flow in Hoshimi's Washi & traditional ink aesthetic:
 * 1. Asymmetric Washi colophon with vertical `星見 / ホシミ` masthead & legal consent
 * 2. Reused Nippon traditional color specimen hero card & 3+12 swatch dots
 * 3. Minimal hairline permission checklist (mandatory notification permission + optional default browser)
 */
@AndroidEntryPoint
class WelcomeActivity : FragmentActivity() {

    @Inject
    lateinit var preferences: BrowserPreferences

    private lateinit var binding: ActivityWelcomeBinding
    private lateinit var introBinding: ViewWelcomeIntroBinding
    private lateinit var themeBinding: ViewWelcomeThemeBinding
    private lateinit var permsBinding: ViewWelcomePermissionsBinding

    private var isNight: Boolean = false
    private lateinit var selectedColor: NipponColor
    private var currentSpecimenBg: Int = 0
    private var specimenAnimator: ValueAnimator? = null
    private var hasRequestedNotificationOnce: Boolean = false
    private var pendingEnterShellAfterNotifGrant: Boolean = false
    private var lastNotifGranted: Boolean? = null
    private var lastDefaultHeld: Boolean? = null
    private var agreedToTerms: Boolean = false
    private var currentPage: Int = PAGE_INTRO

    private data class SwatchCell(
        val outerRing: FrameLayout,
        val innerDot: View,
        val checkIcon: ImageView,
        val color: NipponColor
    )

    private val swatchCells = mutableListOf<SwatchCell>()
    private val checkInterpolator = FastOutSlowInInterpolator()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        updatePermissionStates(animateChecks = true)
        updateNavigationChrome(currentPage)
        val shouldEnter = pendingEnterShellAfterNotifGrant
        pendingEnterShellAfterNotifGrant = false
        if (granted) {
            if (shouldEnter) {
                finishOnboardingAndEnterShell()
            }
        } else {
            Toast.makeText(this, R.string.welcome_perm_notif_required_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private val defaultBrowserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updatePermissionStates(animateChecks = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWelcomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        isNight = NipponThemeColors.isNightMode(this)
        currentPage = savedInstanceState?.getInt(STATE_CURRENT_PAGE, PAGE_INTRO)
            ?.coerceIn(PAGE_INTRO, TOTAL_PAGES - 1) ?: PAGE_INTRO
        agreedToTerms = savedInstanceState?.getBoolean(STATE_AGREED_TO_TERMS, false) ?: false
        hasRequestedNotificationOnce = savedInstanceState?.getBoolean(STATE_HAS_REQUESTED_NOTIF, false) ?: false
        pendingEnterShellAfterNotifGrant = savedInstanceState?.getBoolean(STATE_PENDING_ENTER_SHELL, false) ?: false
        val savedColorId = savedInstanceState?.getString(STATE_SELECTED_COLOR_ID)
            ?: NipponThemeColors.getCachedId(this)
        selectedColor = NipponThemeColors.byId(savedColorId)
        currentSpecimenBg = selectedColor.specimenBandForNightMode(isNight)

        val inflater = LayoutInflater.from(this)
        introBinding = ViewWelcomeIntroBinding.inflate(inflater, binding.welcomePager, false)
        themeBinding = ViewWelcomeThemeBinding.inflate(inflater, binding.welcomePager, false)
        permsBinding = ViewWelcomePermissionsBinding.inflate(inflater, binding.welcomePager, false)

        setupInsets()
        setupIntroPage()
        setupThemePage()
        setupPermissionsPage()
        setupPagerAndNavigation()
        setupBackDispatcher()
        applyAccentTheme(selectedColor, animateSpecimen = false)
        updateNavigationChrome(currentPage)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_CURRENT_PAGE, currentPage)
        outState.putBoolean(STATE_AGREED_TO_TERMS, agreedToTerms)
        outState.putBoolean(STATE_HAS_REQUESTED_NOTIF, hasRequestedNotificationOnce)
        outState.putBoolean(STATE_PENDING_ENTER_SHELL, pendingEnterShellAfterNotifGrant)
        if (::selectedColor.isInitialized) {
            outState.putString(STATE_SELECTED_COLOR_ID, selectedColor.id)
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStates(animateChecks = lastNotifGranted != null)
        updateNavigationChrome(currentPage)
    }

    override fun onDestroy() {
        specimenAnimator?.cancel()
        if (::themeBinding.isInitialized) {
            NipponSpecimenHeroBinder.cancelAnimations(themeBinding.specimenBody)
        }
        super.onDestroy()
    }

    private fun setupInsets() {
        val baseTopPad = binding.welcomeTopBar.paddingTop
        val baseBottomPad = binding.welcomeBottomBar.paddingBottom
        val baseLeft = binding.welcomeRoot.paddingLeft
        val baseRight = binding.welcomeRoot.paddingRight

        ViewCompat.setOnApplyWindowInsetsListener(binding.welcomeRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.welcomeRoot.setPadding(
                baseLeft + bars.left,
                0,
                baseRight + bars.right,
                0
            )
            binding.welcomeTopBar.setPadding(
                binding.welcomeTopBar.paddingLeft,
                baseTopPad + bars.top,
                binding.welcomeTopBar.paddingRight,
                binding.welcomeTopBar.paddingBottom
            )
            binding.welcomeBottomBar.setPadding(
                binding.welcomeBottomBar.paddingLeft,
                binding.welcomeBottomBar.paddingTop,
                binding.welcomeBottomBar.paddingRight,
                baseBottomPad + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.welcomeRoot)
    }

    private fun setupIntroPage() {
        introBinding.welcomeBrandWatermark.alpha = if (isNight) 0.095f else 0.075f
        updateConsentSpans(accentColorForChrome(selectedColor))
        introBinding.welcomeConsentText.movementMethod = LinkMovementMethod.getInstance()
        introBinding.welcomeConsentText.highlightColor = Color.TRANSPARENT
    }

    private fun updateConsentSpans(linkColor: Int) {
        val terms = getString(R.string.welcome_terms_link)
        val privacy = getString(R.string.welcome_privacy_link)
        val full = getString(R.string.welcome_consent_template, terms, privacy)
        val spannable = SpannableString(full)

        val termsStart = full.indexOf(terms)
        if (termsStart >= 0) {
            spannable.setSpan(
                makeLegalSpan(linkColor) { LegalDocuments.showTermsDialog(this) },
                termsStart,
                termsStart + terms.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        val privacyStart = full.indexOf(privacy)
        if (privacyStart >= 0) {
            spannable.setSpan(
                makeLegalSpan(linkColor) { LegalDocuments.showPrivacyDialog(this) },
                privacyStart,
                privacyStart + privacy.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        introBinding.welcomeConsentText.text = spannable
    }

    private fun makeLegalSpan(color: Int, onClick: () -> Unit): ClickableSpan = object : ClickableSpan() {
        override fun onClick(widget: View) {
            onClick()
        }

        override fun updateDrawState(ds: TextPaint) {
            ds.color = color
            ds.isUnderlineText = false
        }
    }

    private fun setupThemePage() {
        populateSwatchGrid(themeBinding.welcomeInkGrid, NipponThemeColors.brandInks)
        populateSwatchGrid(themeBinding.welcomeTradGrid, NipponThemeColors.traditionalColors)
    }

    private fun populateSwatchGrid(grid: GridLayout, colors: List<NipponColor>) {
        grid.removeAllViews()
        val density = resources.displayMetrics.density
        val dotSizePx = (36f * density).toInt()
        val ringSizePx = (44f * density).toInt()
        val checkSizePx = (18f * density).toInt()
        val minCellHeight = (52f * density).toInt()

        colors.forEach { color ->
            val cellContainer = FrameLayout(this).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = minCellHeight
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                }
                isClickable = true
                isFocusable = true
                contentDescription = color.kanji
                setOnClickListener { onSwatchSelected(color) }
            }

            val outerRing = FrameLayout(this).apply {
                layoutParams = FrameLayout.LayoutParams(ringSizePx, ringSizePx, Gravity.CENTER)
            }
            val innerDot = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dotSizePx, dotSizePx, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color.specimenBandForNightMode(isNight))
                    setStroke(
                        (1f * density).toInt().coerceAtLeast(1),
                        ContextCompat.getColor(this@WelcomeActivity, R.color.md_theme_outlineVariant)
                    )
                }
            }
            val checkIcon = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(checkSizePx, checkSizePx, Gravity.CENTER)
                setImageResource(R.drawable.ic_sym_check)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }

            outerRing.addView(innerDot)
            outerRing.addView(checkIcon)
            cellContainer.addView(outerRing)
            grid.addView(cellContainer)

            swatchCells += SwatchCell(outerRing, innerDot, checkIcon, color)
        }
    }

    private fun onSwatchSelected(color: NipponColor) {
        if (color.id == selectedColor.id) return
        selectedColor = color
        NipponThemeColors.saveCachedId(this, color.id)
        (application as? HoshimiApplication)?.appScope?.launch(Dispatchers.IO) {
            preferences.setThemeColorId(color.id)
        }
        applyAccentTheme(color, animateSpecimen = true)
    }

    private fun setupPermissionsPage() {
        permsBinding.welcomeNotifRow.setOnClickListener {
            if (!isNotificationPermissionGranted()) {
                pendingEnterShellAfterNotifGrant = false
                requestNotificationPermission()
            }
        }

        val roleManager = getSystemService(RoleManager::class.java)
        val browserRoleAvailable = roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)
        val defaultVis = if (browserRoleAvailable) View.VISIBLE else View.GONE
        permsBinding.welcomeDefaultBrowserDivider.visibility = defaultVis
        permsBinding.welcomeDefaultBrowserRow.visibility = defaultVis
        permsBinding.welcomeDefaultBrowserRow.setOnClickListener {
            if (!isDefaultBrowserHeld()) {
                requestDefaultBrowserRole()
            }
        }
        updatePermissionStates(animateChecks = false)
    }

    private fun currentNotificationAction(): WelcomePermissionPolicy.NotificationAction {
        val shouldShowRationale = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)
        return WelcomePermissionPolicy.resolveNotificationAction(
            sdkInt = Build.VERSION.SDK_INT,
            isGranted = isNotificationPermissionGranted(),
            hasRequestedOnce = hasRequestedNotificationOnce,
            shouldShowRationale = shouldShowRationale
        )
    }

    private fun requestNotificationPermission() {
        when (currentNotificationAction()) {
            WelcomePermissionPolicy.NotificationAction.ALREADY_GRANTED -> Unit
            WelcomePermissionPolicy.NotificationAction.REQUEST_RUNTIME_PERMISSION -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    hasRequestedNotificationOnce = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            WelcomePermissionPolicy.NotificationAction.OPEN_SYSTEM_SETTINGS -> {
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        }
                    )
                }
            }
        }
    }

    private fun requestDefaultBrowserRole() {
        val roleManager = getSystemService(RoleManager::class.java) ?: return
        if (!roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)) return
        if (roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)) return
        runCatching {
            defaultBrowserLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
        }
    }

    private fun isNotificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    private fun isDefaultBrowserHeld(): Boolean {
        val roleManager = getSystemService(RoleManager::class.java) ?: return false
        return roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER) &&
            roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)
    }

    private fun updatePermissionStates(animateChecks: Boolean) {
        val accent = accentColorForChrome(selectedColor)
        val notifAction = currentNotificationAction()
        val notifGranted = notifAction == WelcomePermissionPolicy.NotificationAction.ALREADY_GRANTED
        val defaultHeld = isDefaultBrowserHeld()

        permsBinding.welcomeNotifIcon.imageTintList = ColorStateList.valueOf(
            if (notifGranted) accent else ContextCompat.getColor(this, R.color.md_theme_onSurfaceVariant)
        )
        permsBinding.welcomeDefaultIcon.imageTintList = ColorStateList.valueOf(
            if (defaultHeld) accent else ContextCompat.getColor(this, R.color.md_theme_onSurfaceVariant)
        )

        permsBinding.welcomeNotifRequiredBadge.visibility =
            if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) View.VISIBLE else View.GONE
        permsBinding.welcomeNotifRequiredBadge.setTextColor(accent)

        bindPermissionRowTrailing(
            actionLabel = permsBinding.welcomeNotifActionLabel,
            checkIcon = permsBinding.welcomeNotifCheckIcon,
            row = permsBinding.welcomeNotifRow,
            granted = notifGranted,
            wasGranted = lastNotifGranted,
            actionText = if (notifAction == WelcomePermissionPolicy.NotificationAction.OPEN_SYSTEM_SETTINGS) {
                getString(R.string.welcome_perm_action_set)
            } else {
                getString(R.string.welcome_perm_action_allow)
            },
            accent = accent,
            animateCheck = animateChecks
        )
        lastNotifGranted = notifGranted

        bindPermissionRowTrailing(
            actionLabel = permsBinding.welcomeDefaultBrowserActionLabel,
            checkIcon = permsBinding.welcomeDefaultBrowserCheckIcon,
            row = permsBinding.welcomeDefaultBrowserRow,
            granted = defaultHeld,
            wasGranted = lastDefaultHeld,
            actionText = getString(R.string.welcome_perm_action_set_default),
            accent = accent,
            animateCheck = animateChecks
        )
        lastDefaultHeld = defaultHeld
    }

    private fun bindPermissionRowTrailing(
        actionLabel: TextView,
        checkIcon: ImageView,
        row: View,
        granted: Boolean,
        wasGranted: Boolean?,
        actionText: String,
        accent: Int,
        animateCheck: Boolean
    ) {
        val density = resources.displayMetrics.density
        row.isClickable = !granted
        row.isFocusable = !granted
        checkIcon.imageTintList = ColorStateList.valueOf(accent)

        if (granted) {
            actionLabel.visibility = View.GONE
            val newlyGranted = wasGranted == false
            if (checkIcon.visibility != View.VISIBLE) {
                checkIcon.visibility = View.VISIBLE
                if (animateCheck && newlyGranted && !MotionTokens.isReducedMotionEnabled(this)) {
                    checkIcon.scaleX = 0.65f
                    checkIcon.scaleY = 0.65f
                    checkIcon.alpha = 0f
                    checkIcon.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(200L)
                        .setInterpolator(checkInterpolator)
                        .start()
                } else {
                    checkIcon.scaleX = 1f
                    checkIcon.scaleY = 1f
                    checkIcon.alpha = 1f
                }
            }
        } else {
            checkIcon.animate().cancel()
            checkIcon.visibility = View.GONE
            actionLabel.visibility = View.VISIBLE
            actionLabel.text = actionText
            actionLabel.setTextColor(accent)
            actionLabel.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 17f * density
                setColor(Color.TRANSPARENT)
                setStroke((1f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(accent, 185))
            }
        }
    }

    private fun setupPagerAndNavigation() {
        val pages = listOf<View>(introBinding.root, themeBinding.root, permsBinding.root)
        binding.welcomePager.adapter = WelcomePagerAdapter(pages)
        binding.welcomePager.offscreenPageLimit = pages.size
        binding.welcomePager.setCurrentItem(currentPage, false)
        binding.welcomePager.isUserInputEnabled = agreedToTerms && currentPage > PAGE_INTRO

        binding.welcomePager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                currentPage = position
                binding.welcomePager.isUserInputEnabled = agreedToTerms && position > PAGE_INTRO
                updateNavigationChrome(position)
                if (position == PAGE_PERMISSIONS) {
                    updatePermissionStates(animateChecks = false)
                }
            }
        })

        binding.welcomeSecondaryButton.setOnClickListener {
            when (currentPage) {
                PAGE_INTRO -> Toast.makeText(this, R.string.welcome_disagree_toast, Toast.LENGTH_SHORT).show()
                else -> binding.welcomePager.setCurrentItem(currentPage - 1, true)
            }
        }

        binding.welcomePrimaryButton.setOnClickListener {
            when (currentPage) {
                PAGE_INTRO -> {
                    agreedToTerms = true
                    binding.welcomePager.isUserInputEnabled = true
                    binding.welcomePager.setCurrentItem(PAGE_THEME, true)
                }
                PAGE_THEME -> binding.welcomePager.setCurrentItem(PAGE_PERMISSIONS, true)
                PAGE_PERMISSIONS -> {
                    if (WelcomePermissionPolicy.shouldFinishOnPrimaryClick(
                            sdkInt = Build.VERSION.SDK_INT,
                            isGranted = isNotificationPermissionGranted()
                        )
                    ) {
                        finishOnboardingAndEnterShell()
                    } else {
                        pendingEnterShellAfterNotifGrant = true
                        requestNotificationPermission()
                    }
                }
            }
        }
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (currentPage > PAGE_INTRO) {
                        binding.welcomePager.setCurrentItem(currentPage - 1, true)
                    } else {
                        finishAffinity()
                    }
                }
            }
        )
    }

    private fun updateNavigationChrome(position: Int) {
        binding.welcomeStepText.text = getString(R.string.welcome_step_format, position + 1, TOTAL_PAGES)
        when (position) {
            PAGE_INTRO -> {
                binding.welcomeSecondaryButton.text = getString(R.string.welcome_disagree)
                binding.welcomePrimaryButton.text = getString(R.string.welcome_agree_continue)
            }
            PAGE_THEME -> {
                binding.welcomeSecondaryButton.text = getString(R.string.welcome_prev)
                binding.welcomePrimaryButton.text = getString(R.string.welcome_next)
            }
            else -> {
                binding.welcomeSecondaryButton.text = getString(R.string.welcome_prev)
                val ready = WelcomePermissionPolicy.shouldFinishOnPrimaryClick(
                    sdkInt = Build.VERSION.SDK_INT,
                    isGranted = isNotificationPermissionGranted()
                )
                binding.welcomePrimaryButton.text = getString(
                    if (ready) R.string.welcome_start else R.string.welcome_grant_and_start
                )
            }
        }
        updateDotIndicators(position, accentColorForChrome(selectedColor))
    }

    private fun updateDotIndicators(activeIndex: Int, activeColor: Int) {
        val density = resources.displayMetrics.density
        val inactiveColor = ContextCompat.getColor(this, R.color.md_theme_outlineVariant)
        val dots = listOf(binding.welcomeDot0, binding.welcomeDot1, binding.welcomeDot2)
        dots.forEachIndexed { idx, dot ->
            val active = idx == activeIndex
            val lp = dot.layoutParams
            val targetW = ((if (active) 20f else 6f) * density).toInt()
            if (lp.width != targetW) {
                lp.width = targetW
                dot.layoutParams = lp
            }
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 3f * density
                setColor(if (active) activeColor else inactiveColor)
            }
        }
    }

    private fun applyAccentTheme(color: NipponColor, animateSpecimen: Boolean) {
        val accent = accentColorForChrome(color)
        val onAccent = NipponSpecimenHeroBinder.contrastingForeground(accent)

        // Primary CTA & dots
        binding.welcomePrimaryButton.backgroundTintList = ColorStateList.valueOf(accent)
        binding.welcomePrimaryButton.setTextColor(onAccent)
        updateDotIndicators(currentPage, accent)

        // Intro page: bottom-left watermark, accent hairline, editorial numbers, legal links
        introBinding.welcomeBrandWatermark.imageTintList = ColorStateList.valueOf(accent)
        introBinding.welcomeTaglineAccentRule.setBackgroundColor(accent)
        introBinding.welcomePillarNum1.setTextColor(accent)
        introBinding.welcomePillarNum2.setTextColor(accent)
        introBinding.welcomePillarNum3.setTextColor(accent)
        updateConsentSpans(accent)

        // Theme page: reused Nippon specimen hero card (no mini preview pill)
        val targetBg = color.specimenBandForNightMode(isNight)
        val heroFg = NipponSpecimenHeroBinder.heroForegroundColor(targetBg)
        themeBinding.welcomeSpecimenWatermark.imageTintList = ColorStateList.valueOf(heroFg)
        NipponSpecimenHeroBinder.bind(
            binding = themeBinding.specimenBody,
            color = color,
            fgColor = heroFg,
            animateBars = animateSpecimen,
            reducedMotion = MotionTokens.isReducedMotionEnabled(this),
            showMiniPreview = false
        )

        specimenAnimator?.cancel()
        if (animateSpecimen && !MotionTokens.isReducedMotionEnabled(this) && currentSpecimenBg != targetBg) {
            specimenAnimator = ValueAnimator.ofObject(ArgbEvaluator(), currentSpecimenBg, targetBg).apply {
                duration = 240L
                addUpdateListener { anim ->
                    val v = anim.animatedValue as Int
                    currentSpecimenBg = v
                    themeBinding.welcomeSpecimenCard.setCardBackgroundColor(v)
                }
                start()
            }
        } else {
            currentSpecimenBg = targetBg
            themeBinding.welcomeSpecimenCard.setCardBackgroundColor(targetBg)
        }

        // Swatch selection rings
        val density = resources.displayMetrics.density
        swatchCells.forEach { cell ->
            val selected = cell.color.id == color.id
            cell.outerRing.background = if (selected) {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke((2f * density).toInt().coerceAtLeast(2), accent)
                }
            } else {
                null
            }
            cell.checkIcon.visibility = if (selected) View.VISIBLE else View.GONE
            if (selected) {
                val dotBg = cell.color.specimenBandForNightMode(isNight)
                cell.checkIcon.imageTintList = ColorStateList.valueOf(
                    NipponSpecimenHeroBinder.contrastingForeground(dotBg)
                )
            }
        }

        // Permissions page rows
        updatePermissionStates(animateChecks = false)
    }

    private fun accentColorForChrome(color: NipponColor): Int = color.swatchForNightMode(isNight)

    private fun finishOnboardingAndEnterShell() {
        val chosenId = selectedColor.id
        NipponThemeColors.saveCachedId(this, chosenId)
        OnboardingStore.markCompleted(this)
        (application as? HoshimiApplication)?.appScope?.launch(Dispatchers.IO) {
            preferences.setThemeColorId(chosenId)
        }

        val forward = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_FORWARD_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_FORWARD_INTENT)
        }
        val target = Intent(this, ShellActivity::class.java).apply {
            if (forward != null && forward.action != Intent.ACTION_MAIN) {
                action = forward.action
                data = forward.data
                type = forward.type
                forward.extras?.let { putExtras(it) }
                val grantFlags = forward.flags and (
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
                if (grantFlags != 0) {
                    addFlags(grantFlags)
                }
            }
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(target)
        finish()
    }

    private class WelcomePagerAdapter(
        private val pages: List<View>
    ) : RecyclerView.Adapter<WelcomePagerAdapter.PageHolder>() {

        override fun getItemCount(): Int = pages.size

        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val view = pages[viewType]
            (view.parent as? ViewGroup)?.removeView(view)
            view.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            return PageHolder(view)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) = Unit

        class PageHolder(view: View) : RecyclerView.ViewHolder(view)
    }

    companion object {
        private const val PAGE_INTRO = 0
        private const val PAGE_THEME = 1
        private const val PAGE_PERMISSIONS = 2
        private const val TOTAL_PAGES = 3
        private const val EXTRA_FORWARD_INTENT = "extra_forward_intent"
        private const val STATE_CURRENT_PAGE = "state_current_page"
        private const val STATE_AGREED_TO_TERMS = "state_agreed_to_terms"
        private const val STATE_HAS_REQUESTED_NOTIF = "state_has_requested_notif"
        private const val STATE_PENDING_ENTER_SHELL = "state_pending_enter_shell"
        private const val STATE_SELECTED_COLOR_ID = "state_selected_color_id"

        fun createIntent(context: Context, forwardIntent: Intent? = null): Intent =
            Intent(context, WelcomeActivity::class.java).apply {
                if (forwardIntent != null && forwardIntent.action != Intent.ACTION_MAIN) {
                    putExtra(EXTRA_FORWARD_INTENT, forwardIntent)
                }
            }
    }
}

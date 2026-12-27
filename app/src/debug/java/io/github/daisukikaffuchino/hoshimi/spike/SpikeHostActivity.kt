package io.github.daisukikaffuchino.hoshimi.spike

import android.os.Bundle
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySpikeBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Milestone 0 Spike runner Activity.
 * Inherits directly from `FragmentActivity` (no AppCompat) with `Theme.DeviceDefault.DayNight`.
 */
@AndroidEntryPoint
class SpikeHostActivity : FragmentActivity() {

    private lateinit var binding: ActivitySpikeBinding
    private val noAppCompatSpike = NoAppCompatShellSpike()
    var lastInsetsSnapshot: NoAppCompatShellSpike.InsetsSnapshot? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySpikeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        noAppCompatSpike.attachEdgeToEdgeInsets(
            rootView = binding.rootContainer,
            topBar = binding.topBar,
            bottomBar = binding.bottomBar
        ) { snapshot ->
            lastInsetsSnapshot = snapshot
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    finish()
                }
            }
        )

        binding.runSpikesButton.setOnClickListener {
            runAllSpikes()
        }
        runAllSpikes()
    }

    private fun runAllSpikes() {
        lifecycleScope.launch {
            val results = mutableListOf<SpikeResult>()

            results += noAppCompatSpike.verifyHost(this@SpikeHostActivity)

            results += MultiProfileSpike().run {
                WebView(this@SpikeHostActivity)
            }

            val docStartWebView = WebView(this@SpikeHostActivity)
            results += DocumentStartScriptSpike().run(docStartWebView)
            docStartWebView.destroy()

            results += withContext(Dispatchers.IO) {
                MediaStoreRandomWriteSpike(contentResolver).run()
            }

            binding.logTextView.text = results.joinToString(separator = "\n\n") { result ->
                val badge = when {
                    result.passed && result.degraded -> "[DEGRADED-PASS]"
                    result.passed -> "[PASS]"
                    else -> "[FAIL]"
                }
                "$badge ${result.name}\n  ${result.detail}"
            }
        }
    }
}

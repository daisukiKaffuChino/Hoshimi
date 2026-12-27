package io.github.daisukikaffuchino.hoshimi.spike

import android.content.Context
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArchitectureSpikesInstrumentedTest {

    @Test
    fun spike3MediaStoreRandomWritePassesOnDevice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val result = MediaStoreRandomWriteSpike(context.contentResolver).run()
        assertTrue("Spike 3 failed: ${result.detail}", result.passed)
    }

    @Test
    fun spike1Spike2AndSpike4PassOnSpikeHostActivity() {
        ActivityScenario.launch(SpikeHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val s4 = NoAppCompatShellSpike().verifyHost(activity)
                assertTrue("Spike 4 failed: ${s4.detail}", s4.passed)

                val s1 = MultiProfileSpike().run { WebView(activity) }
                assertTrue("Spike 1 failed: ${s1.detail}", s1.passed)

                val webView = WebView(activity)
                val s2 = DocumentStartScriptSpike().run(webView)
                webView.destroy()
                assertTrue("Spike 2 failed: ${s2.detail}", s2.passed || s2.degraded)
            }
        }
    }
}

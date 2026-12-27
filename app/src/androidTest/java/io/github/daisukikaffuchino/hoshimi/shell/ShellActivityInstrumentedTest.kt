package io.github.daisukikaffuchino.hoshimi.shell

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShellActivityInstrumentedTest {

    @Test
    fun shellActivityHostsHoshimiWebViewInFrameLayoutAndHandlesExplicitIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = ShellIntents.openUrl(
            context = context,
            url = "data:text/html;charset=utf-8,<h1>HoshimiTest</h1>",
            source = "instrumented_test"
        )

        ActivityScenario.launch<ShellActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val host = activity.findViewById<FrameLayout>(R.id.webViewContainer)
                assertEquals(1, host.childCount)
                assertTrue(host.getChildAt(0) is HoshimiWebView)
            }
        }
    }

    @Test
    fun onRenderProcessGoneRebuildsWebViewWithoutCrashingApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = ShellIntents.openUrl(
            context = context,
            url = "data:text/html;charset=utf-8,<p>BeforeCrash</p>",
            source = "crash_test"
        )

        ActivityScenario.launch<ShellActivity>(intent).use { scenario ->
            var originalWebView: HoshimiWebView? = null
            scenario.onActivity { activity ->
                val host = activity.findViewById<FrameLayout>(R.id.webViewContainer)
                originalWebView = host.getChildAt(0) as HoshimiWebView
                originalWebView!!.loadUrl("chrome://crash")
            }

            // Wait up to 8s for renderer crash + in-place rebuild + crash banner
            val recoveredLatch = CountDownLatch(1)
            var rebuiltWebView: HoshimiWebView? = null
            var bannerVisible = false

            val deadline = System.currentTimeMillis() + 8_000L
            while (System.currentTimeMillis() < deadline && recoveredLatch.count > 0) {
                scenario.onActivity { activity ->
                    val host = activity.findViewById<FrameLayout>(R.id.webViewContainer)
                    val current = host.getChildAt(0) as? HoshimiWebView
                    val banner = activity.findViewById<View>(R.id.crashBanner)
                    if (current != null && current !== originalWebView && banner.visibility == View.VISIBLE) {
                        rebuiltWebView = current
                        bannerVisible = true
                        recoveredLatch.countDown()
                    }
                }
                if (recoveredLatch.count > 0) {
                    Thread.sleep(200L)
                }
            }

            assertTrue("Expected renderer crash recovery within 8s", recoveredLatch.await(100, TimeUnit.MILLISECONDS))
            assertNotSame(originalWebView, rebuiltWebView)
            assertTrue("Original crashed WebView should be destroyed safely", originalWebView!!.isDestroyedSafely)
            assertTrue("Crash recovery banner should be visible", bannerVisible)
        }
    }
}

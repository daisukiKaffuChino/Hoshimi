package io.github.daisukikaffuchino.hoshimi.userscript

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptUrlMatcherTest {

    @Test
    fun buildJsUrlCondition_doesNotEmitJvmQuoteEscapesForExplicitHttpsScheme() {
        val cond = UserScriptUrlMatcher.buildJsUrlCondition(
            matches = listOf("https://example.com/*"),
            excludeMatches = emptyList(),
            includes = emptyList(),
            excludes = emptyList()
        )
        assertFalse("JS regex condition must not contain JVM \\Q escape: $cond", cond.contains("\\Q"))
        assertFalse("JS regex condition must not contain JVM \\E escape: $cond", cond.contains("\\E"))
        assertTrue("JS regex condition should match https scheme: $cond", cond.contains("^https:\\\\/\\\\/"))
    }
}

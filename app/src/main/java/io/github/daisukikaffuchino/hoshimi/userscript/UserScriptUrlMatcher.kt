package io.github.daisukikaffuchino.hoshimi.userscript

/**
 * Pre-compiled URL matching rules for a single UserScript so repeated navigations
 * avoid re-compiling regexes.
 */
class CompiledUserScriptRules(
    val matches: List<String>,
    val excludeMatches: List<String>,
    val includes: List<String>,
    val excludes: List<String>
) {
    private val compiledMatches = matches.mapNotNull { UserScriptUrlMatcher.compileMatchPattern(it) }
    private val compiledExcludeMatches = excludeMatches.mapNotNull { UserScriptUrlMatcher.compileMatchPattern(it) }
    private val compiledIncludes = includes.mapNotNull { UserScriptUrlMatcher.compileIncludeRule(it) }
    private val compiledExcludes = excludes.mapNotNull { UserScriptUrlMatcher.compileIncludeRule(it) }

    fun matchesUrl(url: String): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        if (compiledExcludeMatches.any { it.matches(url) }) return false
        if (compiledExcludes.any { it.matches(url) }) return false
        return compiledMatches.any { it.matches(url) } ||
            compiledIncludes.any { it.matches(url) }
    }

    /**
     * Checks whether a script could legally match at least one URL under [origin]
     * (used natively when validating `ORIGIN_PREDICATE_SCOPED` Bridge tokens).
     */
    fun matchesOrigin(origin: String): Boolean {
        if (!origin.startsWith("http://", ignoreCase = true) &&
            !origin.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val cleanOrigin = origin.trimEnd('/')
        if (matches.any { UserScriptUrlMatcher.originMatchesPattern(it, cleanOrigin) }) return true
        if (includes.any { UserScriptUrlMatcher.originMatchesInclude(it, cleanOrigin) }) return true
        return false
    }
}

/**
 * Pure-Kotlin `@match`, `@exclude-match`, `@include`, and `@exclude` URL matcher
 * implementing Chrome/Tampermonkey match pattern semantics plus `.tld` support,
 * pre-compiled predicates, AndroidX `addDocumentStartJavaScript` origin sets, and
 * compact JS URL-guard expressions for persistent per-tab `document-start` scripts.
 */
object UserScriptUrlMatcher {

    private const val TLD_REGEX_FRAGMENT = """(?:\.[a-z]{2,12}){1,2}"""

    fun matchesScript(
        url: String,
        matches: List<String>,
        excludeMatches: List<String>,
        includes: List<String>,
        excludes: List<String>
    ): Boolean = CompiledUserScriptRules(matches, excludeMatches, includes, excludes).matchesUrl(url)

    /**
     * Evaluates a Chrome/Tampermonkey `@match` pattern:
     * `<all_urls>` or `<scheme>://<host><path>` where scheme is `*`/`http`/`https`,
     * host is `*`/`*.example.com`/`example.com`/`example.tld`, and path supports `*` wildcards.
     */
    fun matchesPattern(pattern: String, url: String): Boolean =
        compileMatchPattern(pattern)?.matches(url) == true

    /**
     * Evaluates a `@include` / `@exclude` rule (supports `/regex/`, `.tld`, and `*` globbing).
     */
    fun matchesIncludeRule(rule: String, url: String): Boolean =
        compileIncludeRule(rule)?.matches(url) == true

    internal class CompiledPattern(
        private val matchAllHttp: Boolean = false,
        private val patScheme: String = "",
        private val hostRegex: Regex? = null,
        private val pathRegex: Regex? = null,
        private val rawRegex: Regex? = null
    ) {
        fun matches(url: String): Boolean {
            if (matchAllHttp) return true
            if (rawRegex != null) return rawRegex.containsMatchIn(url)

            val urlSchemeEnd = url.indexOf("://")
            if (urlSchemeEnd <= 0) return false
            val urlScheme = url.substring(0, urlSchemeEnd).lowercase()
            val schemeOk = when (patScheme) {
                "*" -> urlScheme == "http" || urlScheme == "https"
                else -> patScheme == urlScheme
            }
            if (!schemeOk) return false

            val urlAfterScheme = url.substring(urlSchemeEnd + 3)
            val urlPathStart = urlAfterScheme.indexOf('/')
            val urlHostPort = (if (urlPathStart >= 0) urlAfterScheme.substring(0, urlPathStart) else urlAfterScheme).lowercase()
            val urlHost = urlHostPort.substringBefore(':')
            val urlPath = if (urlPathStart >= 0) urlAfterScheme.substring(urlPathStart) else "/"

            if (hostRegex != null && !hostRegex.matches(urlHost)) return false
            if (pathRegex != null && !pathRegex.matches(urlPath)) return false
            return true
        }
    }

    internal fun compileMatchPattern(pattern: String): CompiledPattern? {
        val pat = pattern.trim()
        if (pat.isEmpty()) return null
        if (pat == "<all_urls>" || pat == "*") return CompiledPattern(matchAllHttp = true)

        val schemeEnd = pat.indexOf("://")
        if (schemeEnd <= 0) return compileIncludeRule(pat)

        val patScheme = pat.substring(0, schemeEnd).lowercase()
        val afterScheme = pat.substring(schemeEnd + 3)
        val pathStart = afterScheme.indexOf('/')
        val patHost = (if (pathStart >= 0) afterScheme.substring(0, pathStart) else afterScheme).lowercase()
        val patPath = if (pathStart >= 0) afterScheme.substring(pathStart) else "/*"

        val hostRegex = compileHostRegex(patHost)
        val pathRegex = globToRegex(patPath, supportTld = false)
        return CompiledPattern(
            patScheme = patScheme,
            hostRegex = hostRegex,
            pathRegex = pathRegex
        )
    }

    internal fun compileIncludeRule(rule: String): CompiledPattern? {
        val trimmed = rule.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith('/') && trimmed.endsWith('/') && trimmed.length > 2) {
            val regex = runCatching {
                Regex(trimmed.substring(1, trimmed.length - 1), RegexOption.IGNORE_CASE)
            }.getOrNull() ?: return null
            return CompiledPattern(rawRegex = regex)
        }
        val regex = globToRegex(trimmed, supportTld = true)
        return CompiledPattern(rawRegex = regex)
    }

    internal fun originMatchesPattern(pattern: String, origin: String): Boolean {
        val pat = pattern.trim()
        if (pat.isEmpty()) return false
        if (pat == "<all_urls>" || pat == "*") return true
        val schemeEnd = pat.indexOf("://")
        if (schemeEnd <= 0) return originMatchesInclude(pat, origin)

        val patScheme = pat.substring(0, schemeEnd).lowercase()
        val afterScheme = pat.substring(schemeEnd + 3)
        val patHost = afterScheme.substringBefore('/').lowercase()

        val origSchemeEnd = origin.indexOf("://")
        if (origSchemeEnd <= 0) return false
        val origScheme = origin.substring(0, origSchemeEnd).lowercase()
        val schemeOk = when (patScheme) {
            "*" -> origScheme == "http" || origScheme == "https"
            else -> patScheme == origScheme
        }
        if (!schemeOk) return false
        val origHost = origin.substring(origSchemeEnd + 3).substringBefore('/').substringBefore(':').lowercase()
        return compileHostRegex(patHost).matches(origHost)
    }

    internal fun originMatchesInclude(rule: String, origin: String): Boolean {
        val trimmed = rule.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith('/') && trimmed.endsWith('/') && trimmed.length > 2) {
            // Regex includes may match path or host; conservatively allow origin if scheme is http/https
            return true
        }
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return true
        val incScheme = trimmed.substring(0, schemeEnd).lowercase()
        val afterScheme = trimmed.substring(schemeEnd + 3)
        val incHost = afterScheme.substringBefore('/').substringBefore(':').lowercase()

        val origSchemeEnd = origin.indexOf("://")
        if (origSchemeEnd <= 0) return false
        val origScheme = origin.substring(0, origSchemeEnd).lowercase()
        val origHost = origin.substring(origSchemeEnd + 3).substringBefore('/').substringBefore(':').lowercase()
        if (!incScheme.contains('*') && incScheme != origScheme) return false
        return compileHostRegex(incHost).matches(origHost)
    }

    /**
     * Converts `@match` / `@include` patterns into AndroidX `WebViewCompat.addDocumentStartJavaScript`
     * `allowedOriginRules`. Falls back to `setOf("*")` when patterns contain wildcards/regexes/.tld.
     * Note: exact JS URL filtering is ALWAYS enforced inside the injected IIFE through [buildJsUrlCondition].
     */
    fun toWebViewOriginRules(matches: List<String>, includes: List<String>): Set<String> {
        val rules = LinkedHashSet<String>()
        for (raw in matches) {
            val pat = raw.trim()
            if (pat.isEmpty()) continue
            if (pat == "<all_urls>" || pat == "*" || pat.contains(".tld", ignoreCase = true)) {
                return setOf("*")
            }
            val schemeEnd = pat.indexOf("://")
            if (schemeEnd <= 0) return setOf("*")
            val scheme = pat.substring(0, schemeEnd).lowercase()
            val host = pat.substring(schemeEnd + 3).substringBefore('/').substringBefore(':').lowercase()
            if (host.isEmpty() || host == "*") return setOf("*")

            val schemes = when (scheme) {
                "*" -> listOf("http", "https")
                "http", "https" -> listOf(scheme)
                else -> continue
            }
            if (host.startsWith("*.")) {
                val base = host.removePrefix("*.")
                if (base.contains('*') || base.isEmpty()) return setOf("*")
                schemes.forEach { s ->
                    rules += "$s://$base"
                    rules += "$s://*.$base"
                }
            } else if (host.contains('*')) {
                return setOf("*")
            } else {
                schemes.forEach { s -> rules += "$s://$host" }
            }
        }

        if (includes.isNotEmpty()) {
            // Includes can contain arbitrary regexes, globs, or .tld; broaden origin set and rely on JS guard.
            return setOf("*")
        }
        return if (rules.isEmpty()) setOf("*") else rules
    }

    /**
     * Generates a JS boolean expression evaluated against `location.href` at `document-start`
     * so persistent per-tab scripts only execute on URLs matching `@match`/`@include` and not
     * excluded by `@exclude-match`/`@exclude`.
     */
    fun buildJsUrlCondition(
        matches: List<String>,
        excludeMatches: List<String>,
        includes: List<String>,
        excludes: List<String>
    ): String {
        val incExprs = ArrayList<String>()
        matches.forEach { pat ->
            jsConditionForMatchPattern(pat)?.let { incExprs += it }
        }
        includes.forEach { inc ->
            jsConditionForIncludeRule(inc)?.let { incExprs += it }
        }
        val excExprs = ArrayList<String>()
        excludeMatches.forEach { pat ->
            jsConditionForMatchPattern(pat)?.let { excExprs += it }
        }
        excludes.forEach { exc ->
            jsConditionForIncludeRule(exc)?.let { excExprs += it }
        }

        val incJoined = if (incExprs.isEmpty()) "false" else incExprs.joinToString(" || ")
        return if (excExprs.isEmpty()) {
            "($incJoined)"
        } else {
            "(($incJoined) && !(${excExprs.joinToString(" || ")}))"
        }
    }

    private fun jsConditionForMatchPattern(pattern: String): String? {
        val pat = pattern.trim()
        if (pat.isEmpty()) return null
        if (pat == "<all_urls>" || pat == "*") return "/^https?:\\/\\//i.test(location.href)"
        val schemeEnd = pat.indexOf("://")
        if (schemeEnd <= 0) return jsConditionForIncludeRule(pat)

        val patScheme = pat.substring(0, schemeEnd).lowercase()
        val afterScheme = pat.substring(schemeEnd + 3)
        val pathStart = afterScheme.indexOf('/')
        val patHost = (if (pathStart >= 0) afterScheme.substring(0, pathStart) else afterScheme).lowercase()
        val patPath = if (pathStart >= 0) afterScheme.substring(pathStart) else "/*"

        val schemeSrc = when (patScheme) {
            "*" -> "https?"
            "http", "https" -> patScheme
            else -> return null
        }
        val hostSrc = hostPatternSource(patHost)
        val pathSrc = globBodySource(patPath, supportTld = false)
        val regexSrc = "^$schemeSrc:\\/\\/$hostSrc(?::\\d+)?$pathSrc$"
        return "${toJsRegexLiteral(regexSrc, "i")}.test(location.href)"
    }

    private fun jsConditionForIncludeRule(rule: String): String? {
        val trimmed = rule.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith('/') && trimmed.endsWith('/') && trimmed.length > 2) {
            val inner = trimmed.substring(1, trimmed.length - 1)
            if (runCatching { Regex(inner) }.isFailure) return null
            return "${toJsRegexLiteral(inner, "i")}.test(location.href)"
        }
        val regexSrc = "^${globBodySource(trimmed, supportTld = true)}$"
        return "${toJsRegexLiteral(regexSrc, "i")}.test(location.href)"
    }

    private fun toJsRegexLiteral(patternSource: String, flags: String): String {
        val safe = patternSource.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        val quoted = StringBuilder(safe.length + 2).append('"')
        for (ch in safe) {
            when (ch) {
                '\\' -> quoted.append("\\\\")
                '"' -> quoted.append("\\\"")
                '\n' -> quoted.append("\\n")
                '\r' -> quoted.append("\\r")
                else -> quoted.append(ch)
            }
        }
        quoted.append('"')
        return "new RegExp($quoted,\"$flags\")"
    }

    private fun compileHostRegex(patHost: String): Regex =
        Regex("^${hostPatternSource(patHost)}$", RegexOption.IGNORE_CASE)

    private fun hostPatternSource(patHost: String): String = when {
        patHost == "*" -> "[^/:?#]+"
        patHost.startsWith("*.") -> {
            val base = patHost.removePrefix("*.")
            "(?:[^/:?#]+\\.)?${globBodySource(base, supportTld = true)}"
        }
        else -> globBodySource(patHost, supportTld = true)
    }

    private fun globToRegex(glob: String, supportTld: Boolean): Regex =
        Regex("^${globBodySource(glob, supportTld)}$", RegexOption.IGNORE_CASE)

    private fun globBodySource(glob: String, supportTld: Boolean): String {
        val sb = StringBuilder(glob.length + 12)
        var i = 0
        while (i < glob.length) {
            if (supportTld &&
                glob.startsWith(".tld", i, ignoreCase = true) &&
                (i + 4 == glob.length || !glob[i + 4].isLetterOrDigit())
            ) {
                sb.append(TLD_REGEX_FRAGMENT)
                i += 4
                continue
            }
            val ch = glob[i]
            when (ch) {
                '*' -> sb.append(".*")
                '.', '+', '?', '(', ')', '[', ']', '{', '}', '\\', '^', '$', '|' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }
}

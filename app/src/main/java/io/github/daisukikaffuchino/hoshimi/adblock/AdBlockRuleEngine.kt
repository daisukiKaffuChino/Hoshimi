package io.github.daisukikaffuchino.hoshimi.adblock

/**
 * Resource type bitmask used to evaluate EasyList / ABP `$script`, `$image`, `$stylesheet`,
 * `$xmlhttprequest`, `$subdocument`, `$media`, `$font`, and `$other` modifiers.
 */
object AdBlockResourceType {
    const val OTHER = 1 shl 0
    const val SCRIPT = 1 shl 1
    const val IMAGE = 1 shl 2
    const val STYLESHEET = 1 shl 3
    const val XMLHTTPREQUEST = 1 shl 4
    const val SUBDOCUMENT = 1 shl 5
    const val MEDIA = 1 shl 6
    const val FONT = 1 shl 7
    const val ALL = OTHER or SCRIPT or IMAGE or STYLESHEET or XMLHTTPREQUEST or SUBDOCUMENT or MEDIA or FONT
}

/**
 * High-performance clean-room EasyList / Adblock Plus engine with:
 * - O(1) domain hash set lookup (suffix walk) for `||domain^` and `@@||domain^` rules
 * - Token inverted index (`token -> candidate rules`) for general URL/wildcard patterns
 * - Resource type filtering (`$script`, `$image`, `$stylesheet`, `$xhr`, `$subdocument`, etc.)
 * - Document-level whitelisting (`@@...$document`, `$elemhide`, `$generichide`)
 * - Global + domain-scoped Cosmetic CSS aggregation with `#@#` exception support and `:has()` support
 * - Immutable compiled snapshots for zero-lock reads inside `shouldInterceptRequest()`
 */
data class AdBlockStats(
    val networkBlockCount: Int = 0,
    val networkExceptionCount: Int = 0,
    val cosmeticRuleCount: Int = 0
)

class CompiledNetworkRule(
    val rawPattern: String,
    val isException: Boolean,
    val domainAnchor: String?,
    val startAnchored: Boolean,
    val thirdPartyOnly: Boolean?,
    val includeDomains: Set<String>?,
    val excludeDomains: Set<String>?,
    val includeTypes: Int = 0,
    val excludeTypes: Int = 0,
    private val regex: Regex?,
    private val literalNeedle: String?
) {
    fun matches(
        urlLower: String,
        requestHost: String,
        pageHost: String?,
        resourceType: Int = AdBlockResourceType.ALL
    ): Boolean {
        if (resourceType != AdBlockResourceType.ALL) {
            if (includeTypes != 0 && (includeTypes and resourceType) == 0) return false
            if (excludeTypes != 0 && (excludeTypes and resourceType) != 0) return false
        }
        if (thirdPartyOnly != null && pageHost != null) {
            val isThirdParty = !AdBlockRuleEngine.isSameRegistrableDomain(requestHost, pageHost)
            if (thirdPartyOnly != isThirdParty) return false
        }
        if (includeDomains != null || excludeDomains != null) {
            if (pageHost.isNullOrEmpty()) return false
            if (excludeDomains != null && AdBlockRuleEngine.matchesAnyDomain(pageHost, excludeDomains)) {
                return false
            }
            if (includeDomains != null && !AdBlockRuleEngine.matchesAnyDomain(pageHost, includeDomains)) {
                return false
            }
        }
        if (domainAnchor != null) {
            if (requestHost != domainAnchor && !requestHost.endsWith(".$domainAnchor")) {
                return false
            }
        }
        if (literalNeedle != null) {
            return if (startAnchored) {
                urlLower.startsWith(literalNeedle)
            } else {
                urlLower.contains(literalNeedle)
            }
        }
        return regex?.containsMatchIn(urlLower) == true
    }
}

class CompiledAdBlockSnapshot(
    private val blockedDomains: Set<String>,
    private val exceptionDomains: Set<String>,
    private val blockTokenIndex: Map<String, List<CompiledNetworkRule>>,
    private val exceptionTokenIndex: Map<String, List<CompiledNetworkRule>>,
    private val blockFallbackRules: List<CompiledNetworkRule>,
    private val exceptionFallbackRules: List<CompiledNetworkRule>,
    private val documentExceptionDomains: Set<String>,
    private val documentExceptionRules: List<CompiledNetworkRule>,
    private val elemHideExceptionDomains: Set<String>,
    private val elemHideExceptionRules: List<CompiledNetworkRule>,
    private val genericHideExceptionDomains: Set<String>,
    private val genericHideExceptionRules: List<CompiledNetworkRule>,
    private val globalCosmeticSelectors: List<String>,
    private val domainCosmeticSelectors: Map<String, List<String>>,
    private val domainCosmeticExceptions: Map<String, Set<String>>,
    val stats: AdBlockStats
) {
    fun isDocumentWhitelisted(pageUrl: String?): Boolean =
        matchesPageException(pageUrl, documentExceptionDomains, documentExceptionRules)

    fun isElemHideWhitelisted(pageUrl: String?): Boolean =
        matchesPageException(pageUrl, elemHideExceptionDomains, elemHideExceptionRules)

    fun isGenericHideWhitelisted(pageUrl: String?): Boolean =
        matchesPageException(pageUrl, genericHideExceptionDomains, genericHideExceptionRules)

    fun shouldBlock(
        requestUrl: String,
        pageUrl: String?,
        resourceType: Int = AdBlockResourceType.ALL
    ): Boolean {
        val urlLower = requestUrl.lowercase()
        if (!urlLower.startsWith("http://") && !urlLower.startsWith("https://")) {
            return false
        }
        val requestHost = AdBlockRuleEngine.extractHost(urlLower) ?: return false
        if (requestHost == INTERNAL_ASSET_HOST) return false

        if (isDocumentWhitelisted(pageUrl)) {
            return false
        }

        val pageHost = pageUrl?.let { AdBlockRuleEngine.extractHost(it.lowercase()) }

        // 1. Whitelist (@@) fast domain check + token index
        if (AdBlockRuleEngine.matchesAnyDomain(requestHost, exceptionDomains)) {
            return false
        }
        val tokens = AdBlockRuleEngine.extractTokens(urlLower)
        if (matchesIndexedRules(urlLower, requestHost, pageHost, resourceType, tokens, exceptionTokenIndex, exceptionFallbackRules)) {
            return false
        }

        // 2. Fast O(1) pure domain block check
        if (AdBlockRuleEngine.matchesAnyDomain(requestHost, blockedDomains)) {
            return true
        }

        // 3. Token inverted index + fallback check
        return matchesIndexedRules(urlLower, requestHost, pageHost, resourceType, tokens, blockTokenIndex, blockFallbackRules)
    }

    fun cosmeticSelectorsForDomain(domain: String?, pageUrl: String? = null): List<String> {
        val effectivePageUrl = pageUrl?.takeIf { it.isNotBlank() }
            ?: domain?.trim()?.takeIf { it.isNotEmpty() }?.let { "https://$it/" }

        if (isDocumentWhitelisted(effectivePageUrl) || isElemHideWhitelisted(effectivePageUrl)) {
            return emptyList()
        }
        val skipGeneric = isGenericHideWhitelisted(effectivePageUrl)

        val normalized = domain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: effectivePageUrl?.let { AdBlockRuleEngine.extractHost(it.lowercase()) }
        val exceptions = HashSet<String>()
        val result = LinkedHashSet<String>()

        if (normalized != null) {
            AdBlockRuleEngine.forEachHostSuffix(normalized) { suffix ->
                domainCosmeticExceptions[suffix]?.let { exceptions.addAll(it) }
            }
        }

        if (!skipGeneric) {
            for (selector in globalCosmeticSelectors) {
                if (selector !in exceptions) {
                    result += selector
                }
            }
        }

        if (normalized != null) {
            AdBlockRuleEngine.forEachHostSuffix(normalized) { suffix ->
                domainCosmeticSelectors[suffix]?.forEach { selector ->
                    if (selector !in exceptions) {
                        result += selector
                    }
                }
            }
        }
        return result.toList()
    }

    fun cosmeticCssForDomain(domain: String?, pageUrl: String? = null): String {
        val selectors = cosmeticSelectorsForDomain(domain, pageUrl)
        if (selectors.isEmpty()) return ""
        val sb = StringBuilder(selectors.size * 24)
        var i = 0
        while (i < selectors.size) {
            val end = minOf(i + SELECTORS_PER_CSS_BLOCK, selectors.size)
            for (j in i until end) {
                if (j > i) sb.append(',')
                sb.append(selectors[j])
            }
            sb.append("{display:none!important;}\n")
            i = end
        }
        return sb.toString()
    }

    private fun matchesPageException(
        pageUrl: String?,
        domainSet: Set<String>,
        rules: List<CompiledNetworkRule>
    ): Boolean {
        if (pageUrl.isNullOrBlank()) return false
        if (domainSet.isEmpty() && rules.isEmpty()) return false
        val pageLower = pageUrl.lowercase()
        val pageHost = AdBlockRuleEngine.extractHost(pageLower) ?: return false
        if (AdBlockRuleEngine.matchesAnyDomain(pageHost, domainSet)) return true
        for (rule in rules) {
            if (rule.matches(pageLower, pageHost, pageHost, AdBlockResourceType.ALL)) return true
        }
        return false
    }

    private fun matchesIndexedRules(
        urlLower: String,
        requestHost: String,
        pageHost: String?,
        resourceType: Int,
        tokens: List<String>,
        tokenIndex: Map<String, List<CompiledNetworkRule>>,
        fallbackRules: List<CompiledNetworkRule>
    ): Boolean {
        if (tokenIndex.isNotEmpty()) {
            var checked: HashSet<CompiledNetworkRule>? = null
            for (token in tokens) {
                val bucket = tokenIndex[token] ?: continue
                for (rule in bucket) {
                    if (checked != null && !checked.add(rule)) continue
                    if (rule.matches(urlLower, requestHost, pageHost, resourceType)) return true
                    if (checked == null && bucket.size > 1) {
                        checked = HashSet<CompiledNetworkRule>(8).apply { add(rule) }
                    }
                }
            }
        }
        for (rule in fallbackRules) {
            if (rule.matches(urlLower, requestHost, pageHost, resourceType)) return true
        }
        return false
    }

    companion object {
        private const val INTERNAL_ASSET_HOST = "appassets.androidplatform.net"
        private const val SELECTORS_PER_CSS_BLOCK = 80

        val EMPTY = CompiledAdBlockSnapshot(
            blockedDomains = emptySet(),
            exceptionDomains = emptySet(),
            blockTokenIndex = emptyMap(),
            exceptionTokenIndex = emptyMap(),
            blockFallbackRules = emptyList(),
            exceptionFallbackRules = emptyList(),
            documentExceptionDomains = emptySet(),
            documentExceptionRules = emptyList(),
            elemHideExceptionDomains = emptySet(),
            elemHideExceptionRules = emptyList(),
            genericHideExceptionDomains = emptySet(),
            genericHideExceptionRules = emptyList(),
            globalCosmeticSelectors = emptyList(),
            domainCosmeticSelectors = emptyMap(),
            domainCosmeticExceptions = emptyMap(),
            stats = AdBlockStats()
        )
    }
}

data class RuleValidationError(
    val lineNumber: Int,
    val line: String,
    val reason: String
)

object AdBlockRuleEngine {

    private val PURE_DOMAIN_ANCHOR_REGEX = Regex("""^[a-z0-9.-]+$""")
    private val TOKEN_SPLIT_REGEX = Regex("""[^a-z0-9]+""")
    private val COMMON_STOP_TOKENS = setOf("http", "https", "www", "com", "net", "org", "html", "htm")

    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif")
    private val SCRIPT_EXTENSIONS = setOf("js", "mjs", "cjs")
    private val CSS_EXTENSIONS = setOf("css")
    private val MEDIA_EXTENSIONS = setOf("mp4", "webm", "m3u8", "mpd", "mp3", "ogg", "m4a", "wav", "flac", "ts")
    private val FONT_EXTENSIONS = setOf("woff", "woff2", "ttf", "otf", "eot")

    /**
     * Infers an [AdBlockResourceType] bitmask from Chromium `WebResourceRequest` hints.
     * Priority: `Sec-Fetch-Dest` -> `X-Requested-With: XMLHttpRequest` -> `Accept` -> URL extension.
     */
    fun inferResourceType(
        urlLower: String,
        acceptHeader: String?,
        requestedWithHeader: String?,
        secFetchDest: String?
    ): Int {
        val dest = secFetchDest?.trim()?.lowercase().orEmpty()
        when (dest) {
            "image" -> return AdBlockResourceType.IMAGE
            "script", "worker", "sharedworker", "serviceworker" -> return AdBlockResourceType.SCRIPT
            "style" -> return AdBlockResourceType.STYLESHEET
            "iframe", "frame", "object", "embed" -> return AdBlockResourceType.SUBDOCUMENT
            "video", "audio", "track" -> return AdBlockResourceType.MEDIA
            "font" -> return AdBlockResourceType.FONT
            "empty" -> return AdBlockResourceType.XMLHTTPREQUEST
        }

        if (requestedWithHeader?.contains("XMLHttpRequest", ignoreCase = true) == true) {
            return AdBlockResourceType.XMLHTTPREQUEST
        }

        val accept = acceptHeader?.lowercase().orEmpty()
        if (accept.isNotEmpty() && accept != "*/*") {
            when {
                accept.startsWith("image/") -> return AdBlockResourceType.IMAGE
                accept.startsWith("text/css") -> return AdBlockResourceType.STYLESHEET
                accept.startsWith("application/javascript") || accept.startsWith("text/javascript") -> {
                    return AdBlockResourceType.SCRIPT
                }
                accept.startsWith("font/") -> return AdBlockResourceType.FONT
                accept.startsWith("video/") || accept.startsWith("audio/") -> return AdBlockResourceType.MEDIA
                accept.startsWith("text/html") -> return AdBlockResourceType.SUBDOCUMENT
                accept.startsWith("application/json") -> return AdBlockResourceType.XMLHTTPREQUEST
            }
        }

        val pathOnly = urlLower.substringBefore('?').substringBefore('#')
        val lastDot = pathOnly.lastIndexOf('.')
        val lastSlash = pathOnly.lastIndexOf('/')
        if (lastDot > lastSlash && lastDot >= 0 && lastDot < pathOnly.lastIndex) {
            val ext = pathOnly.substring(lastDot + 1)
            return when {
                ext in IMAGE_EXTENSIONS -> AdBlockResourceType.IMAGE
                ext in SCRIPT_EXTENSIONS -> AdBlockResourceType.SCRIPT
                ext in CSS_EXTENSIONS -> AdBlockResourceType.STYLESHEET
                ext in MEDIA_EXTENSIONS -> AdBlockResourceType.MEDIA
                ext in FONT_EXTENSIONS -> AdBlockResourceType.FONT
                else -> AdBlockResourceType.OTHER
            }
        }
        return AdBlockResourceType.OTHER
    }

    fun compile(ruleSources: List<String>): CompiledAdBlockSnapshot {
        val blockedDomains = HashSet<String>(512)
        val exceptionDomains = HashSet<String>(64)
        val blockTokenIndex = HashMap<String, MutableList<CompiledNetworkRule>>(512)
        val exceptionTokenIndex = HashMap<String, MutableList<CompiledNetworkRule>>(64)
        val blockFallbackRules = ArrayList<CompiledNetworkRule>()
        val exceptionFallbackRules = ArrayList<CompiledNetworkRule>()

        val documentExceptionDomains = HashSet<String>(16)
        val documentExceptionRules = ArrayList<CompiledNetworkRule>()
        val elemHideExceptionDomains = HashSet<String>(16)
        val elemHideExceptionRules = ArrayList<CompiledNetworkRule>()
        val genericHideExceptionDomains = HashSet<String>(16)
        val genericHideExceptionRules = ArrayList<CompiledNetworkRule>()

        val globalCosmetic = LinkedHashSet<String>(128)
        val domainCosmetic = HashMap<String, MutableList<String>>(64)
        val domainCosmeticExceptions = HashMap<String, MutableSet<String>>(16)

        var networkBlockCount = 0
        var networkExceptionCount = 0
        var cosmeticCount = 0

        for (source in ruleSources) {
            source.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith('!') || line.startsWith('[')) {
                    return@forEach
                }

                // Cosmetic exception: domain#@#selector
                val cosmeticExcIdx = line.indexOf("#@#")
                if (cosmeticExcIdx >= 0) {
                    val domainsPart = line.substring(0, cosmeticExcIdx).trim()
                    val selector = line.substring(cosmeticExcIdx + 3).trim()
                    if (selector.isNotEmpty() && domainsPart.isNotEmpty()) {
                        domainsPart.split(',').forEach { rawDomain ->
                            val d = rawDomain.trim().lowercase()
                            if (d.isNotEmpty()) {
                                domainCosmeticExceptions.getOrPut(d) { HashSet() }.add(selector)
                            }
                        }
                    }
                    return@forEach
                }

                // Cosmetic hiding rule: [domains]##selector (supports standard CSS including :has())
                val cosmeticIdx = line.indexOf("##")
                if (cosmeticIdx >= 0 && !line.contains("#?#") && !line.contains("#$#")) {
                    val domainsPart = line.substring(0, cosmeticIdx).trim()
                    val selector = line.substring(cosmeticIdx + 2).trim()
                    if (selector.isEmpty()) return@forEach
                    if (domainsPart.isEmpty()) {
                        if (globalCosmetic.add(selector)) cosmeticCount++
                    } else {
                        var hasPositiveDomain = false
                        var hasNegativeDomain = false
                        domainsPart.split(',').forEach { rawDomain ->
                            val d = rawDomain.trim().lowercase()
                            if (d.isEmpty()) return@forEach
                            if (d.startsWith('~')) {
                                val exc = d.substring(1)
                                if (exc.isNotEmpty()) {
                                    domainCosmeticExceptions.getOrPut(exc) { HashSet() }.add(selector)
                                    hasNegativeDomain = true
                                }
                            } else {
                                domainCosmetic.getOrPut(d) { ArrayList() }.add(selector)
                                cosmeticCount++
                                hasPositiveDomain = true
                            }
                        }
                        if (!hasPositiveDomain && hasNegativeDomain) {
                            if (globalCosmetic.add(selector)) cosmeticCount++
                        }
                    }
                    return@forEach
                }

                // Network rule (block or @@ exception)
                val isException = line.startsWith("@@")
                val body = if (isException) line.substring(2) else line
                if (body.isEmpty()) return@forEach

                val dollarIdx = body.lastIndexOf('$')
                val isPureRegexWithoutOptions = body.startsWith('/') && body.endsWith('/') && body.length > 2
                val patternPart: String
                val optionsPart: String?
                if (dollarIdx > 0 && !isPureRegexWithoutOptions) {
                    patternPart = body.substring(0, dollarIdx)
                    optionsPart = body.substring(dollarIdx + 1)
                } else {
                    patternPart = body
                    optionsPart = null
                }

                var thirdPartyOnly: Boolean? = null
                var includeDomains: MutableSet<String>? = null
                var excludeDomains: MutableSet<String>? = null
                var includeTypes = 0
                var excludeTypes = 0
                var isDocException = false
                var isElemHideException = false
                var isGenericHideException = false
                var hasRegularTypeOrScope = false

                if (!optionsPart.isNullOrBlank()) {
                    var unsupported = false
                    optionsPart.split(',').forEach { rawOpt ->
                        val opt = rawOpt.trim().lowercase()
                        when {
                            opt == "third-party" || opt == "3p" -> {
                                thirdPartyOnly = true
                                hasRegularTypeOrScope = true
                            }
                            opt == "~third-party" || opt == "1p" -> {
                                thirdPartyOnly = false
                                hasRegularTypeOrScope = true
                            }
                            opt.startsWith("domain=") -> {
                                opt.substring(7).split('|').forEach { d ->
                                    val clean = d.trim()
                                    if (clean.startsWith('~')) {
                                        val excl = clean.substring(1)
                                        if (excl.isNotEmpty()) {
                                            if (excludeDomains == null) excludeDomains = HashSet()
                                            excludeDomains!!.add(excl)
                                        }
                                    } else if (clean.isNotEmpty()) {
                                        if (includeDomains == null) includeDomains = HashSet()
                                        includeDomains!!.add(clean)
                                    }
                                }
                                hasRegularTypeOrScope = true
                            }
                            opt == "document" || opt == "doc" -> {
                                if (isException) isDocException = true else unsupported = true
                            }
                            opt == "elemhide" -> {
                                if (isException) isElemHideException = true else unsupported = true
                            }
                            opt == "generichide" -> {
                                if (isException) isGenericHideException = true else unsupported = true
                            }
                            opt == "popup" -> unsupported = true
                            else -> {
                                val negated = opt.startsWith('~')
                                val key = if (negated) opt.substring(1) else opt
                                val flag = when (key) {
                                    "script" -> AdBlockResourceType.SCRIPT
                                    "image", "img" -> AdBlockResourceType.IMAGE
                                    "stylesheet", "css" -> AdBlockResourceType.STYLESHEET
                                    "xmlhttprequest", "xhr" -> AdBlockResourceType.XMLHTTPREQUEST
                                    "subdocument", "frame", "object", "embed" -> AdBlockResourceType.SUBDOCUMENT
                                    "media" -> AdBlockResourceType.MEDIA
                                    "font" -> AdBlockResourceType.FONT
                                    "other" -> AdBlockResourceType.OTHER
                                    else -> 0
                                }
                                if (flag != 0) {
                                    if (negated) excludeTypes = excludeTypes or flag else includeTypes = includeTypes or flag
                                    hasRegularTypeOrScope = true
                                }
                            }
                        }
                    }
                    if (unsupported) return@forEach
                }

                val patLower = patternPart.lowercase()

                // Page-level exception modifiers: @@||domain^$document / $elemhide / $generichide
                if (isException && (isDocException || isElemHideException || isGenericHideException)) {
                    val pureDomain = if (patLower.startsWith("||")) {
                        patLower.removePrefix("||").removeSuffix("^").takeIf {
                            it.contains('.') && PURE_DOMAIN_ANCHOR_REGEX.matches(it)
                        }
                    } else {
                        null
                    }
                    if (pureDomain != null && includeDomains == null && excludeDomains == null) {
                        if (isDocException) documentExceptionDomains.add(pureDomain)
                        if (isElemHideException) elemHideExceptionDomains.add(pureDomain)
                        if (isGenericHideException) genericHideExceptionDomains.add(pureDomain)
                    } else {
                        compileGeneralNetworkRule(
                            patternLower = patLower,
                            isException = true,
                            thirdPartyOnly = null,
                            includeDomains = includeDomains,
                            excludeDomains = excludeDomains,
                            includeTypes = 0,
                            excludeTypes = 0
                        )?.let { rule ->
                            if (isDocException) documentExceptionRules += rule
                            if (isElemHideException) elemHideExceptionRules += rule
                            if (isGenericHideException) genericHideExceptionRules += rule
                        }
                    }
                    networkExceptionCount++
                    if (!hasRegularTypeOrScope) {
                        return@forEach
                    }
                }

                val hasOptions = thirdPartyOnly != null ||
                    includeDomains != null ||
                    excludeDomains != null ||
                    includeTypes != 0 ||
                    excludeTypes != 0

                // Fast path: pure `||example.com^` or `||example.com` with no extra path or options.
                if (!hasOptions && patLower.startsWith("||")) {
                    val stripped = patLower.removePrefix("||").removeSuffix("^")
                    if (stripped.contains('.') && PURE_DOMAIN_ANCHOR_REGEX.matches(stripped)) {
                        if (isException) {
                            if (exceptionDomains.add(stripped)) networkExceptionCount++
                        } else {
                            if (blockedDomains.add(stripped)) networkBlockCount++
                        }
                        return@forEach
                    }
                }

                val compiled = compileGeneralNetworkRule(
                    patternLower = patLower,
                    isException = isException,
                    thirdPartyOnly = thirdPartyOnly,
                    includeDomains = includeDomains,
                    excludeDomains = excludeDomains,
                    includeTypes = includeTypes,
                    excludeTypes = excludeTypes
                ) ?: return@forEach

                val indexToken = pickBestIndexToken(patLower)
                if (isException) {
                    networkExceptionCount++
                    if (indexToken != null) {
                        exceptionTokenIndex.getOrPut(indexToken) { ArrayList() }.add(compiled)
                    } else {
                        exceptionFallbackRules += compiled
                    }
                } else {
                    networkBlockCount++
                    if (indexToken != null) {
                        blockTokenIndex.getOrPut(indexToken) { ArrayList() }.add(compiled)
                    } else {
                        blockFallbackRules += compiled
                    }
                }
            }
        }

        return CompiledAdBlockSnapshot(
            blockedDomains = blockedDomains,
            exceptionDomains = exceptionDomains,
            blockTokenIndex = blockTokenIndex,
            exceptionTokenIndex = exceptionTokenIndex,
            blockFallbackRules = blockFallbackRules,
            exceptionFallbackRules = exceptionFallbackRules,
            documentExceptionDomains = documentExceptionDomains,
            documentExceptionRules = documentExceptionRules,
            elemHideExceptionDomains = elemHideExceptionDomains,
            elemHideExceptionRules = elemHideExceptionRules,
            genericHideExceptionDomains = genericHideExceptionDomains,
            genericHideExceptionRules = genericHideExceptionRules,
            globalCosmeticSelectors = globalCosmetic.toList(),
            domainCosmeticSelectors = domainCosmetic,
            domainCosmeticExceptions = domainCosmeticExceptions,
            stats = AdBlockStats(
                networkBlockCount = networkBlockCount,
                networkExceptionCount = networkExceptionCount,
                cosmeticRuleCount = cosmeticCount
            )
        )
    }

    private fun compileGeneralNetworkRule(
        patternLower: String,
        isException: Boolean,
        thirdPartyOnly: Boolean?,
        includeDomains: Set<String>?,
        excludeDomains: Set<String>?,
        includeTypes: Int,
        excludeTypes: Int
    ): CompiledNetworkRule? {
        if (patternLower.length < 3) return null

        // Regex rule `/.../`
        if (patternLower.startsWith('/') && patternLower.endsWith('/') && patternLower.length > 2) {
            val regex = runCatching { Regex(patternLower.substring(1, patternLower.length - 1)) }.getOrNull()
                ?: return null
            return CompiledNetworkRule(
                rawPattern = patternLower,
                isException = isException,
                domainAnchor = null,
                startAnchored = false,
                thirdPartyOnly = thirdPartyOnly,
                includeDomains = includeDomains,
                excludeDomains = excludeDomains,
                includeTypes = includeTypes,
                excludeTypes = excludeTypes,
                regex = regex,
                literalNeedle = null
            )
        }

        var working = patternLower
        var domainAnchor: String? = null
        var startAnchored = false

        if (working.startsWith("||")) {
            working = working.removePrefix("||")
            val hostEnd = working.indexOfAny(charArrayOf('/', '^', '*', '?', ':'))
            val candidateHost = if (hostEnd > 0) working.substring(0, hostEnd) else working
            if (candidateHost.contains('.') && PURE_DOMAIN_ANCHOR_REGEX.matches(candidateHost)) {
                domainAnchor = candidateHost
                if (hostEnd < 0 || (hostEnd == working.length - 1 && working[hostEnd] == '^')) {
                    return CompiledNetworkRule(
                        rawPattern = patternLower,
                        isException = isException,
                        domainAnchor = domainAnchor,
                        startAnchored = false,
                        thirdPartyOnly = thirdPartyOnly,
                        includeDomains = includeDomains,
                        excludeDomains = excludeDomains,
                        includeTypes = includeTypes,
                        excludeTypes = excludeTypes,
                        regex = null,
                        literalNeedle = domainAnchor
                    )
                }
            }
        } else if (working.startsWith('|')) {
            working = working.removePrefix("|")
            startAnchored = true
        }

        val endAnchored = working.endsWith('|')
        if (endAnchored) {
            working = working.removeSuffix("|")
        }

        val hasWildcardOrSeparator = working.contains('*') || working.contains('^') || endAnchored
        if (!hasWildcardOrSeparator) {
            return CompiledNetworkRule(
                rawPattern = patternLower,
                isException = isException,
                domainAnchor = domainAnchor,
                startAnchored = startAnchored,
                thirdPartyOnly = thirdPartyOnly,
                includeDomains = includeDomains,
                excludeDomains = excludeDomains,
                includeTypes = includeTypes,
                excludeTypes = excludeTypes,
                regex = null,
                literalNeedle = working
            )
        }

        val regexText = buildString {
            if (startAnchored) append('^')
            for (ch in working) {
                when (ch) {
                    '*' -> append(".*")
                    '^' -> append("(?:[^a-z0-9_.%-]|$)")
                    '.', '+', '?', '(', ')', '[', ']', '{', '}', '\\', '$', '|' -> {
                        append('\\').append(ch)
                    }
                    else -> append(ch)
                }
            }
            if (endAnchored) append('$')
        }
        val regex = runCatching { Regex(regexText) }.getOrNull() ?: return null
        return CompiledNetworkRule(
            rawPattern = patternLower,
            isException = isException,
            domainAnchor = domainAnchor,
            startAnchored = startAnchored,
            thirdPartyOnly = thirdPartyOnly,
            includeDomains = includeDomains,
            excludeDomains = excludeDomains,
            includeTypes = includeTypes,
            excludeTypes = excludeTypes,
            regex = regex,
            literalNeedle = null
        )
    }

    fun extractHost(urlLower: String): String? {
        val afterScheme = urlLower.substringAfter("://", "")
        if (afterScheme.isEmpty()) return null
        val hostPort = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = hostPort.substringAfter('@').substringBefore(':')
        return host.takeIf { it.isNotEmpty() }
    }

    fun forEachHostSuffix(host: String, action: (String) -> Unit) {
        var current = host
        while (current.isNotEmpty()) {
            action(current)
            val dot = current.indexOf('.')
            if (dot < 0) break
            current = current.substring(dot + 1)
        }
    }

    fun matchesAnyDomain(host: String, domainSet: Set<String>): Boolean {
        if (domainSet.isEmpty()) return false
        var current = host
        while (current.isNotEmpty()) {
            if (current in domainSet) return true
            val dot = current.indexOf('.')
            if (dot < 0) break
            current = current.substring(dot + 1)
        }
        return false
    }

    fun isSameRegistrableDomain(hostA: String, hostB: String): Boolean {
        if (hostA == hostB) return true
        return registrableRoot(hostA) == registrableRoot(hostB)
    }

    private fun registrableRoot(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val lastTwo = "${parts[parts.size - 2]}.${parts.last()}"
        val multiPartTld = parts[parts.size - 2] in setOf("co", "com", "org", "net", "gov", "edu", "ac") &&
            parts.last().length == 2
        return if (multiPartTld && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun extractTokens(textLower: String): List<String> =
        TOKEN_SPLIT_REGEX.split(textLower)
            .filter { it.length >= 3 && it !in COMMON_STOP_TOKENS }

    private fun pickBestIndexToken(patternLower: String): String? {
        // Avoid regex literals or wildcard-split partial tokens when picking an index key.
        if (patternLower.startsWith('/') && patternLower.endsWith('/')) return null
        val safeSegments = patternLower.split('*')
        val candidates = ArrayList<String>()
        for (segment in safeSegments) {
            val parts = TOKEN_SPLIT_REGEX.split(segment)
            for (i in parts.indices) {
                val token = parts[i]
                if (token.length < 3 || token in COMMON_STOP_TOKENS) continue
                // Skip tokens touching wildcard boundary to prevent missing superstring matches.
                if (safeSegments.size > 1 && (i == 0 || i == parts.lastIndex)) continue
                candidates += token
            }
        }
        return candidates.maxByOrNull { it.length }
    }

    /**
     * Estimates saved network payload bytes for a blocked request by resource type.
     */
    fun estimateSavedBytesForResourceType(resourceType: Int): Long = when (resourceType) {
        AdBlockResourceType.MEDIA -> 262_144L
        AdBlockResourceType.IMAGE -> 65_536L
        AdBlockResourceType.SCRIPT -> 49_152L
        AdBlockResourceType.FONT -> 40_960L
        AdBlockResourceType.SUBDOCUMENT -> 32_768L
        AdBlockResourceType.STYLESHEET -> 24_576L
        AdBlockResourceType.XMLHTTPREQUEST -> 8_192L
        else -> 12_288L
    }

    /**
     * Validates a multi-line custom rule list (one ABP/EasyList rule per line).
     * Returns any syntax errors with 1-based line numbers so callers can surface them
     * without discarding the user's input.
     */
    fun validateCustomRulesText(rawText: String): List<RuleValidationError> {
        val errors = ArrayList<RuleValidationError>()
        rawText.lineSequence().forEachIndexed { idx, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('!') || line.startsWith('[')) {
                return@forEachIndexed
            }
            val lineNum = idx + 1
            val cosmeticExcIdx = line.indexOf("#@#")
            val cosmeticIdx = line.indexOf("##")
            if (cosmeticExcIdx >= 0 || (cosmeticIdx >= 0 && !line.contains("#?#") && !line.contains("#$#"))) {
                val sepLen = if (cosmeticExcIdx >= 0) 3 else 2
                val sepIdx = if (cosmeticExcIdx >= 0) cosmeticExcIdx else cosmeticIdx
                val selector = line.substring(sepIdx + sepLen).trim()
                if (selector.isEmpty()) {
                    errors += RuleValidationError(lineNum, line, "Empty CSS selector")
                } else if (selector.contains('{') || selector.contains('}') ||
                    selector.contains("</style", ignoreCase = true)
                ) {
                    errors += RuleValidationError(lineNum, line, "CSS declaration block not allowed in selector")
                } else if (!hasBalancedBrackets(selector)) {
                    errors += RuleValidationError(lineNum, line, "Unbalanced brackets in selector")
                }
                return@forEachIndexed
            }

            if (line.contains("#?#") || line.contains("#$#")) {
                return@forEachIndexed
            }

            val isException = line.startsWith("@@")
            val body = if (isException) line.substring(2) else line
            if (body.isEmpty()) {
                errors += RuleValidationError(lineNum, line, "Empty exception rule")
                return@forEachIndexed
            }
            if (body.any { it.isWhitespace() }) {
                errors += RuleValidationError(lineNum, line, "Whitespace in network rule")
                return@forEachIndexed
            }
            val isPureRegex = body.startsWith('/') && body.endsWith('/') && body.length > 2
            if (isPureRegex) {
                val pattern = body.substring(1, body.length - 1)
                if (runCatching { Regex(pattern) }.isFailure) {
                    errors += RuleValidationError(lineNum, line, "Invalid regex")
                }
                return@forEachIndexed
            }
            val dollarIdx = body.lastIndexOf('$')
            val patternPart = if (dollarIdx > 0) body.substring(0, dollarIdx) else body
            if (dollarIdx > 0 && dollarIdx == body.lastIndex) {
                errors += RuleValidationError(lineNum, line, "Empty options after '$'")
                return@forEachIndexed
            }
            if (patternPart.length < 3) {
                errors += RuleValidationError(lineNum, line, "Rule pattern too short")
            }
        }
        return errors
    }

    private fun hasBalancedBrackets(selector: String): Boolean {
        var parens = 0
        var squares = 0
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (ch in selector) {
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\') {
                escaped = true
                continue
            }
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle
                continue
            }
            if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                continue
            }
            if (inSingle || inDouble) continue
            when (ch) {
                '(' -> parens++
                ')' -> if (--parens < 0) return false
                '[' -> squares++
                ']' -> if (--squares < 0) return false
            }
        }
        return !inSingle && !inDouble && parens == 0 && squares == 0
    }

    /**
     * Builds and validates a single-domain cosmetic rule (`<domain>##<selector>`) from an
     * authoritative tab [originUrl] and an untrusted page-reported [rawSelector].
     * Rejects missing/non-domain origins, multi-line payloads, rule-separator smuggling,
     * and CSS declaration blocks (`{` / `}`).
     */
    fun buildValidatedMarkedCosmeticRule(originUrl: String?, rawSelector: String): String? {
        val host = extractHost(originUrl.orEmpty())
            ?.trim()
            ?.lowercase()
            ?.trimEnd('.')
            ?.takeIf { it.isNotEmpty() && PURE_DOMAIN_ANCHOR_REGEX.matches(it) }
            ?: return null

        if (rawSelector.any { it == '\n' || it == '\r' || it == '\u0000' || it == '{' || it == '}' }) {
            return null
        }
        val selector = rawSelector.trim()
        if (selector.isEmpty() || selector.length > MAX_MARKED_SELECTOR_LENGTH) return null
        if (selector.contains("##") ||
            selector.contains("#@#") ||
            selector.contains("#?#") ||
            selector.contains("#$#") ||
            selector.contains("</style", ignoreCase = true)
        ) {
            return null
        }
        val candidate = "$host##$selector"
        return candidate.takeIf { validateCustomRulesText(it).isEmpty() }
    }

    /**
     * Infers the ABP resource type bitmask directly from a request URL and HTTP request header map.
     */
    fun inferResourceTypeFromHeaders(urlString: String, headers: Map<String, String>?): Int =
        inferResourceType(
            urlLower = urlString.lowercase(),
            acceptHeader = headerIgnoreCase(headers, "Accept"),
            requestedWithHeader = headerIgnoreCase(headers, "X-Requested-With"),
            secFetchDest = headerIgnoreCase(headers, "Sec-Fetch-Dest")
        )

    private fun headerIgnoreCase(headers: Map<String, String>?, name: String): String? {
        if (headers.isNullOrEmpty()) return null
        headers[name]?.let { return it }
        for ((k, v) in headers) {
            if (k.equals(name, ignoreCase = true)) return v
        }
        return null
    }

    private const val MAX_MARKED_SELECTOR_LENGTH = 1024
}

package io.github.daisukikaffuchino.hoshimi.network

import java.net.InetSocketAddress
import java.net.Proxy

enum class ProxyScheme(val uriPrefix: String) {
    DIRECT(""),
    HTTP("http"),
    HTTPS("https"),
    SOCKS("socks5");

    companion object {
        fun fromStored(value: String?): ProxyScheme =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: DIRECT
    }
}

data class ProxyConfig(
    val scheme: ProxyScheme = ProxyScheme.DIRECT,
    val host: String = "",
    val port: Int = 0,
    val bypassRules: List<String> = DEFAULT_BYPASS_RULES
) {
    val isEnabled: Boolean
        get() = scheme != ProxyScheme.DIRECT && host.isNotBlank() && port in 1..65535

    fun toWebViewProxyUrl(): String? {
        if (!isEnabled) return null
        return "${scheme.uriPrefix}://$host:$port"
    }

    fun toJavaNetProxy(): Proxy {
        if (!isEnabled) return Proxy.NO_PROXY
        val javaType = when (scheme) {
            ProxyScheme.DIRECT -> return Proxy.NO_PROXY
            ProxyScheme.HTTP, ProxyScheme.HTTPS -> Proxy.Type.HTTP
            ProxyScheme.SOCKS -> Proxy.Type.SOCKS
        }
        return Proxy(javaType, InetSocketAddress.createUnresolved(host, port))
    }

    fun shouldBypassHost(targetHost: String?): Boolean {
        if (targetHost.isNullOrBlank()) return false
        val hostLower = targetHost.lowercase()
        return bypassRules.any { rawRule ->
            val rule = rawRule.trim().lowercase()
            when {
                rule.isEmpty() -> false
                rule == "<local>" -> !hostLower.contains('.') || hostLower == "localhost" || hostLower == "127.0.0.1"
                rule.startsWith("*.") -> {
                    val suffix = rule.removePrefix("*.")
                    hostLower == suffix || hostLower.endsWith(".$suffix")
                }
                else -> hostLower == rule
            }
        }
    }

    companion object {
        val DEFAULT_BYPASS_RULES = listOf(
            "localhost",
            "127.0.0.1",
            "appassets.androidplatform.net"
        )

        /**
         * Parses user input such as `http://127.0.0.1:7890`, `socks5://127.0.0.1:1080`,
         * `127.0.0.1:8080`, or blank (meaning DIRECT).
         */
        fun parse(raw: String): ProxyConfig {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.equals("direct", ignoreCase = true)) {
                return ProxyConfig()
            }

            val schemePart = trimmed.substringBefore("://", missingDelimiterValue = "")
            val remainder = if (schemePart.isNotEmpty()) {
                trimmed.substringAfter("://")
            } else {
                trimmed
            }.substringBefore('/')

            val scheme = when (schemePart.lowercase()) {
                "", "http" -> ProxyScheme.HTTP
                "https" -> ProxyScheme.HTTPS
                "socks", "socks4", "socks5" -> ProxyScheme.SOCKS
                else -> return ProxyConfig()
            }

            val colonIdx = remainder.lastIndexOf(':')
            if (colonIdx <= 0 || colonIdx == remainder.lastIndex) return ProxyConfig()
            val host = remainder.substring(0, colonIdx).trim()
            val port = remainder.substring(colonIdx + 1).trim().toIntOrNull() ?: return ProxyConfig()
            if (host.isEmpty() || port !in 1..65535) return ProxyConfig()

            return ProxyConfig(scheme = scheme, host = host, port = port)
        }
    }
}

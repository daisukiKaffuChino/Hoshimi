package io.github.daisukikaffuchino.hoshimi.routing

fun String.isHttpOrHttpsUrl(): Boolean =
    startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

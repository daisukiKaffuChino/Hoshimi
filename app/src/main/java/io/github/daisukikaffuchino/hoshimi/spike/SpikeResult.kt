package io.github.daisukikaffuchino.hoshimi.spike

data class SpikeResult(
    val name: String,
    val passed: Boolean,
    val degraded: Boolean = false,
    val detail: String
)

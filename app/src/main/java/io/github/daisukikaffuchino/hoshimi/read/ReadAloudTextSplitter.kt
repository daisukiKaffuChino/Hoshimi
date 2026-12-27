package io.github.daisukikaffuchino.hoshimi.read

/**
 * Splits long article text into 100–300 character sentence segments on natural punctuation boundaries
 * so `TextToSpeech.speak()` stays well below `getMaxSpeechInputLength()` and supports rewind/skip.
 */
object ReadAloudTextSplitter {

    const val TARGET_MIN_CHARS = 100
    const val TARGET_MAX_CHARS = 280

    private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[。！？.!?;；\n])\s*""")

    fun split(rawText: String, maxChunkChars: Int = TARGET_MAX_CHARS): List<String> {
        val cleaned = rawText.replace(Regex("""[ \t\r]+"""), " ")
            .replace(Regex("""\n{2,}"""), "\n")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        val limit = maxChunkChars.coerceIn(60, 1000)
        val rawSentences = SENTENCE_SPLIT_REGEX.split(cleaned)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = ArrayList<String>()
        val buffer = StringBuilder()

        fun flushBuffer() {
            val s = buffer.toString().trim()
            if (s.isNotEmpty()) chunks += s
            buffer.setLength(0)
        }

        for (sentence in rawSentences) {
            if (sentence.length > limit) {
                flushBuffer()
                var start = 0
                while (start < sentence.length) {
                    val end = minOf(start + limit, sentence.length)
                    chunks += sentence.substring(start, end).trim()
                    start = end
                }
                continue
            }

            if (buffer.isEmpty()) {
                buffer.append(sentence)
            } else if (buffer.length + 1 + sentence.length <= limit) {
                buffer.append(' ').append(sentence)
            } else {
                flushBuffer()
                buffer.append(sentence)
            }

            if (buffer.length >= TARGET_MIN_CHARS && buffer.length >= limit - 40) {
                flushBuffer()
            }
        }
        flushBuffer()
        return chunks
    }
}

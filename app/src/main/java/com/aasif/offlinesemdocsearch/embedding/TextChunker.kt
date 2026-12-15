package com.aasif.offlinesemdocsearch.embedding

/**
 * Splits documents into overlapping chunks along sentence/whitespace boundaries
 * so semantic retrieval can pinpoint relevant passages within long documents.
 */
object TextChunker {

    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?\\n])\\s+")

    /**
     * Splits [text] into chunks of at most [maxChars] characters with [overlapChars]
     * character overlap between consecutive chunks.
     */
    fun chunk(
        text: String,
        maxChars: Int = 360,
        overlapChars: Int = 60
    ): List<String> {
        val normalized = text.trim()
        if (normalized.isEmpty()) return emptyList()
        if (normalized.length <= maxChars) return listOf(normalized)

        val sentences = normalized.split(SENTENCE_SPLIT_REGEX).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            if (sentence.length > maxChars) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                chunks.addAll(splitLongSegment(sentence, maxChars, overlapChars))
                continue
            }

            if (current.isNotEmpty() && current.length + 1 + sentence.length > maxChars) {
                val finalized = current.toString().trim()
                chunks.add(finalized)
                val overlap = finalized.takeLast(overlapChars.coerceAtMost(finalized.length))
                current.clear()
                current.append(overlap).append(' ')
            } else if (current.isNotEmpty()) {
                current.append(' ')
            }
            current.append(sentence)
        }

        if (current.isNotBlank()) {
            chunks.add(current.toString().trim())
        }

        return chunks.distinct()
    }

    private fun splitLongSegment(
        segment: String,
        maxChars: Int,
        overlapChars: Int
    ): List<String> {
        val result = mutableListOf<String>()
        val step = (maxChars - overlapChars).coerceAtLeast(1)
        var start = 0
        while (start < segment.length) {
            val end = (start + maxChars).coerceAtMost(segment.length)
            result.add(segment.substring(start, end).trim())
            if (end == segment.length) break
            start += step
        }
        return result
    }
}

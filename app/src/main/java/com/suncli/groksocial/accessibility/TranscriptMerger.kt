package com.suncli.groksocial.accessibility

/**
 * Deterministic merge for two top-to-bottom views of the same visible chat.
 * An unanchored OCR sequence is not appended because its chronology cannot be
 * established safely against the accessibility sequence.
 */
object TranscriptMerger {
    fun merge(accessibility: String, ocr: String): String {
        val speakerPrefixes = listOf("对方：", "对方:", "我：", "我:", "未知：", "未知:")
        fun isMessage(line: String) = speakerPrefixes.any { line.trim().startsWith(it) }
        fun key(line: String) = line.trim()
            .replace(Regex("[\\s，。！？、,.!?：:]+"), "")
            .lowercase()

        val baseLines = accessibility.lines()
        val firstMessage = baseLines.indexOfFirst { isMessage(it) }
        if (firstMessage < 0) return accessibility
        val header = baseLines.take(firstMessage).filter { it.isNotBlank() }
        val base = baseLines.drop(firstMessage).filter { isMessage(it) }
        val supplement = ocr.lines().filter { isMessage(it) }
        if (base.isEmpty() || supplement.isEmpty()) return accessibility

        val baseKeys = base.map(::key)
        val supplementKeys = supplement.map(::key)
        if (baseKeys.none { it in supplementKeys }) return accessibility

        val lcs = Array(base.size + 1) { IntArray(supplement.size + 1) }
        for (i in base.indices.reversed()) {
            for (j in supplement.indices.reversed()) {
                lcs[i][j] = if (baseKeys[i] == supplementKeys[j]) {
                    1 + lcs[i + 1][j + 1]
                } else {
                    maxOf(lcs[i + 1][j], lcs[i][j + 1])
                }
            }
        }

        val merged = mutableListOf<String>()
        var i = 0
        var j = 0
        while (i < base.size && j < supplement.size) {
            when {
                baseKeys[i] == supplementKeys[j] -> {
                    merged.add(base[i])
                    i++
                    j++
                }
                lcs[i + 1][j] >= lcs[i][j + 1] -> merged.add(base[i++])
                else -> merged.add(supplement[j++])
            }
        }
        while (i < base.size) merged.add(base[i++])
        while (j < supplement.size) merged.add(supplement[j++])
        return (header + merged).joinToString("\n")
    }

    // Only supplement below the last measured bubble on a freshly rechecked screen.
    fun mergeVisible(base: String, ocr: String, lastBottom: Int, tops: List<Int>, composer: Int): String {
        if (lastBottom <= 0 || lastBottom >= composer || ocr.isBlank()) return merge(base, ocr)
        val lines = ocr.lines()
        if (tops.size != lines.size || tops.zipWithNext().any { it.first > it.second }) return merge(base, ocr)
        val tail = lines.filterIndexed { i, row ->
            tops[i] in lastBottom until composer && row.substringBefore("：") in setOf("对方","我","未知") &&
                row.substringAfter("：","").isNotBlank()
        }
        return if (tail.isEmpty()) merge(base,ocr) else base + "\n" + tail.joinToString("\n")
    }
}

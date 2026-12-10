package com.openai.pixivbatchbookmark.ui.collection

import java.text.Normalizer
import java.util.Locale

/**
 * Pure, unit-testable presentation logic for the Compose Wallpaper Search screen.
 */
internal object WallpaperSearchLogic {
    const val MAX_SELECTED_TAGS = 10

    /**
     * Guards against stale/out-of-order suggestion emissions and hides suggestions while
     * Chinese/Japanese IME composition is active.
     */
    fun shouldDisplaySuggestion(
        result: PixivTagSuggestionResult,
        currentText: String,
        composing: Boolean
    ): Boolean {
        if (composing) return false
        val trimmed = currentText.trim()
        if (trimmed.isEmpty()) return false
        if (result is PixivTagSuggestionResult.Idle) return false
        return result.query == trimmed
    }

    /**
     * Returns (primaryLine, secondaryLineOrNull) for a tag suggestion:
     * - When displayName exists and differs from originalTag: primary = displayName, secondary = originalTag.
     * - Otherwise: single line with originalTag.
     */
    fun suggestionLines(item: PixivTagSuggestion): Pair<String, String?> {
        val display = item.displayName?.trim().takeUnless { it.isNullOrEmpty() || it == item.originalTag }
        return if (display != null) display to item.originalTag else item.originalTag to null
    }

    /**
     * Finds all case-insensitive / NFKC-compatible match ranges in [text] for [query]
     * so the UI can apply subtle highlighting only to truly matched characters.
     */
    fun findHighlightRanges(text: String, query: String): List<IntRange> {
        val needle = normalize(query.trim())
        if (needle.isEmpty() || text.isEmpty()) return emptyList()
        val normText = normalize(text)
        // Fast path when normalized length matches original length (common for CJK/ASCII)
        if (normText.length == text.length) {
            val ranges = mutableListOf<IntRange>()
            var start = 0
            while (start < normText.length) {
                val idx = normText.indexOf(needle, start)
                if (idx < 0) break
                ranges.add(idx until (idx + needle.length))
                start = idx + needle.length
            }
            return ranges
        }
        // Fallback: direct case-insensitive search on original text
        val lowerText = text.lowercase(Locale.ROOT)
        val lowerQuery = query.trim().lowercase(Locale.ROOT)
        if (lowerQuery.isEmpty()) return emptyList()
        val ranges = mutableListOf<IntRange>()
        var start = 0
        while (start < lowerText.length) {
            val idx = lowerText.indexOf(lowerQuery, start)
            if (idx < 0) break
            ranges.add(idx until (idx + lowerQuery.length))
            start = idx + lowerQuery.length
        }
        return ranges
    }

    fun addSelectedTag(current: List<String>, originalTag: String): List<String> {
        if (originalTag.isBlank()) return current
        if (originalTag in current) return current
        if (current.size >= MAX_SELECTED_TAGS) return current
        return current + originalTag
    }

    fun removeSelectedTag(current: List<String>, originalTag: String): List<String> =
        current.filterNot { it == originalTag }

    /**
     * Builds the exact search submission payload:
     * - Selected tags are preserved verbatim (including internal spaces) and take precedence.
     * - When no tags are selected, raw input is submitted for Pixiv fuzzy matching.
     */
    fun buildSubmission(selectedTags: List<String>, rawInput: String): Pair<List<String>, String>? {
        val tags = selectedTags.filter(String::isNotBlank).distinct().take(MAX_SELECTED_TAGS)
        if (tags.isNotEmpty()) return tags to ""
        val raw = rawInput.trim()
        if (raw.isEmpty()) return null
        return emptyList<String>() to raw
    }

    fun formatFailureMessage(failure: PixivSearchFailure): String = when (failure.kind) {
        PixivSearchFailureKind.INVALID_INPUT -> "关键词过长或已选标签超过上限（最多 10 个）。"
        PixivSearchFailureKind.NETWORK -> "网络连接失败，请检查网络或 VPN 后重试。"
        PixivSearchFailureKind.LOGIN_REQUIRED -> "当前 Pixiv 会话未登录或已过期，请重新登录。"
        PixivSearchFailureKind.ACCESS_DENIED -> "Pixiv 拒绝访问，请检查账号状态或网络节点。"
        PixivSearchFailureKind.RATE_LIMITED -> {
            val sec = failure.retryAfterSeconds
            if (sec != null && sec > 0) "请求过于频繁，约 $sec 秒后再试。"
            else "Pixiv 请求过于频繁，请稍后再试。"
        }
        PixivSearchFailureKind.UPSTREAM -> "Pixiv 搜索服务暂时不可用，请稍后重试。"
        PixivSearchFailureKind.INVALID_RESPONSE -> "Pixiv 返回内容异常，请稍后重试。"
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
}

package de.mineking.hexo.discord.bot.utils

import java.text.BreakIterator
import java.util.Locale

private const val ELLIPSIS = "…"

/** Truncates to at most [maxLength] UTF-16 code units without splitting a character. */
fun String.truncateWithEllipsis(maxLength: Int): String {
    require(maxLength >= 0) { "Maximum length cannot be negative" }
    if (length <= maxLength) return this
    if (maxLength == 0) return ""

    val contentLength = maxLength - ELLIPSIS.length
    if (contentLength == 0) return ELLIPSIS

    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(this)
    val boundary = iterator.preceding(contentLength + 1).coerceAtLeast(0)

    return substring(0, boundary) + ELLIPSIS
}

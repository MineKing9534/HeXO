@file:OptIn(InternalBoardApi::class)

package de.mineking.hexo.board.parse

import de.mineking.hexo.board.Board
import de.mineking.hexo.board.BoardAttribute
import de.mineking.hexo.board.HexoNotationException
import de.mineking.hexo.board.HexoNotationFormatException
import de.mineking.hexo.board.InternalBoardApi
import de.mineking.hexo.board.focusWinningLines
import de.mineking.hexo.board.mutable
import de.mineking.hexo.board.parse.notation.CombinedNotationParser
import de.mineking.hexo.board.parse.notation.HTTTXNotationParser
import de.mineking.hexo.board.parse.notation.TytoLinkParser
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

interface NotationParser {
    suspend fun parse(notation: String): Board

    companion object {
        object None : NotationParser {
            override suspend fun parse(notation: String) = throw NotImplementedError()
        }

        val Default = None
            .or(TytoLinkParser.allowTurnLabels())
            .or(HTTTXNotationParser.allowTurnLabels())
            .or(CombinedNotationParser.Default)
    }
}

fun NotationParser.focusWinningLines() = object : NotationParser {
    override suspend fun parse(notation: String) = this@focusWinningLines.parse(notation)
        .mutable()
        .focusWinningLines()
}

fun NotationParser.allowTurnLabels(marker: String = "#") = object : NotationParser {
    override suspend fun parse(notation: String): Board {
        val showTurnLabels = notation.startsWith(marker)
        return this@allowTurnLabels.parse(notation.removePrefix(marker))
            .mutable()
            .apply {
                if (showTurnLabels) {
                    attributes[BoardAttribute.ShowTurnNumbers] = true
                }
            }
    }
}

infix fun NotationParser.or(other: NotationParser) = when (this) {
    NotationParser.Companion.None -> other
    else -> object : NotationParser {
        override suspend fun parse(notation: String) = try {
            this@or.parse(notation)
        } catch (_: HexoNotationFormatException) {
            other.parse(notation)
        }
    }
}

abstract class LinkParser(private val prefix: String) : NotationParser {
    final override suspend fun parse(notation: String): Board {
        val trimmedNotation = notation.trim()

        if (!trimmedNotation.startsWith(prefix)) throw HexoNotationFormatException("Invalid link")

        val param = trimmedNotation.substring(startIndex = prefix.length)
        if (""".*\s.*""".toRegex().containsMatchIn(param)) throw HexoNotationException("Invalid parameter")

        return parseLink(param)
    }

    abstract suspend fun parseLink(param: String): Board
}

private object MergeContext : CoroutineContext.Element, CoroutineContext.Key<MergeContext> {
    override val key = this
}

internal suspend fun isInMergeContext() = coroutineContext[MergeContext] != null
internal suspend fun <T> inMergeContext(
    block: suspend () -> T,
): T = suspendCoroutineUninterceptedOrReturn { continuation ->
    block.startCoroutineUninterceptedOrReturn(object : Continuation<T> {
        override val context: CoroutineContext = continuation.context + MergeContext
        override fun resumeWith(result: Result<T>) = continuation.resumeWith(result)
    })
}

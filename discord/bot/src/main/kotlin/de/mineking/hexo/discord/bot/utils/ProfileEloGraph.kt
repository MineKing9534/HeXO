package de.mineking.hexo.discord.bot.utils

import de.mineking.hexo.board.render.image.theme.Color
import de.mineking.hexo.board.render.image.theme.HDSTheme
import de.mineking.hexo.discord.bot.menus.ProfileMenuLocalization
import de.mineking.hexo.game.model.profile.ProfileRating
import de.mineking.hexo.game.model.profile.ProfileRatingHistory
import net.dv8tion.jda.api.interactions.DiscordLocale
import org.jetbrains.kotlinx.kandy.dsl.plot
import org.jetbrains.kotlinx.kandy.ir.Plot
import org.jetbrains.kotlinx.kandy.letsplot.feature.layout
import org.jetbrains.kotlinx.kandy.letsplot.layers.hLine
import org.jetbrains.kotlinx.kandy.letsplot.layers.line
import org.jetbrains.kotlinx.kandy.letsplot.layers.text
import org.jetbrains.kotlinx.kandy.letsplot.settings.LineType
import org.jetbrains.kotlinx.kandy.letsplot.x
import org.jetbrains.kotlinx.kandy.letsplot.y
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.time.toJavaInstant

private const val HISTORY_DAYS = 30
private const val TRANSITION_DAYS = 0.125 // Three hours, about two pixels on a 30-day chart.
private const val TRANSITION_SAMPLES = 8

// Days are measured from the start of the visible history window.
private data class EloPoint(val day: Double, val elo: Double)

private fun ProfileRatingHistory.visibleEloHistory(today: Instant): List<EloPoint> {
    check(history.isNotEmpty())
    val start = today - HISTORY_DAYS.days

    val points = buildList {
        history.lastOrNull { it.timestamp < start }
            ?.let { add(it.copy(timestamp = start)) }

        addAll(history.takeLastWhile { it.timestamp >= start })

        lastOrNull()?.let {
            // If history omits the live rating, allow one bucket for the final transition.
            if (it.rating.elo != current.elo) {
                add(it.copy(timestamp = minOf(it.timestamp + bucketSize, today), rating = current))
            }

            if (last().timestamp < today) {
                add(last().copy(timestamp = today))
            }
        }
    }

    return points.map { EloPoint((it.timestamp - start) / 1.days, it.rating.elo.toDouble()) }
        .associateBy { it.day }.values.toList()
}

private fun List<EloPoint>.stepped() = buildList {
    add(this@stepped.first())
    for ((previous, next) in this@stepped.zipWithNext()) {
        if (previous.elo != next.elo) {
            val transitionStart = EloPoint(maxOf(previous.day, next.day - TRANSITION_DAYS), previous.elo)
            if (transitionStart.day > previous.day) {
                add(transitionStart) // Hold the old rating until the transition begins.
            }
            addAll(roundedTransition(transitionStart, next))
        }
        add(next)
    }
}

private fun roundedTransition(start: EloPoint, end: EloPoint) = (1 until TRANSITION_SAMPLES).map { sample ->
    val progress = sample.toDouble() / TRANSITION_SAMPLES
    val eased = progress * progress * (3 - 2 * progress)
    EloPoint(
        lerp(start.day, end.day, progress),
        lerp(start.elo, end.elo, eased),
    )
}

internal fun ProfileRatingHistory.eloHistoryPlot(locale: DiscordLocale, localization: ProfileMenuLocalization): Plot {
    val today = Clock.System.now()
    val points = visibleEloHistory(today).stepped()
    val (xs, ys) = points.map { it.day to it.elo }.unzip()

    val dateFormat = DateTimeFormatter.ofPattern("dd MMM", locale.toLocale()).withZone(ZoneOffset.UTC)
    val dateBreaks = (0..3).map { index ->
        val x = lerp(xs.first(), xs.last(), index / 3.0)
        x to dateFormat.format((today - HISTORY_DAYS.days + x.days).toJavaInstant())
    }.distinctBy { it.second }

    return plot {
        line {
            x(xs)
            y(ys)
            color = HDSTheme.Default.playerOColor.kandy
            width = 1.5
        }

        val minElo = ys.min()
        val maxElo = maxOf(ys.max(), highest.rating.elo.toDouble(), current.elo.toDouble())
        val labelOffset = (maxElo - minElo).coerceAtLeast(50.0) * 0.04

        fun ratingHLine(color: Color, label: String, above: Boolean, rating: ProfileRating) {
            hLine {
                yIntercept.constant(rating.elo)
                this.color = color.kandy
                type = LineType.DASHED
                width = 1.0
            }

            text {
                x.constant((xs.first() + xs.last()) / 2.0)
                y.constant(rating.elo + if (above) labelOffset else -labelOffset)
                font.color = color.kandy
                this.label = "$label: ${rating.elo}"
            }
        }

        if (highest.rating.elo != current.elo) {
            ratingHLine(HDSTheme.Default.highlightColor, localization.peakLabel(), above = true, highest.rating)
        }
        ratingHLine(HDSTheme.Default.playerXColor, localization.currentLabel(), above = false, current)

        x.axis.expand(0.0, 0.0)
        x.axis.breaksLabeled(*dateBreaks.toTypedArray())
        y.axis.breaks(format = "{.0f}  ")
        y.axis.expand(0.1, 5.0)

        layout {
            style {
                yAxis.title { blank = true }
                yAxis.text { color = Color.rgb(0xeeeeee).kandy }

                xAxis.title { blank = true }
                xAxis.text {
                    color = Color.rgb(0xeeeeee).kandy
                    angle = 0.0
                    hJust = 0.5
                    vJust = 1.0
                    margin(top = 6.0, horizontal = 0.0, bottom = 0.0)
                }
                xAxis.ticks { blank = true }
                xAxis.line { blank = true }

                plotCanvas.background { blank = true }
                plotCanvas.margin(vertical = 6.0, horizontal = 24.0)
                panel.background { blank = true }

                panel.grid.majorXLine { blank = true }
                panel.grid.minorXLine { blank = true }

                panel.grid.majorYLine {
                    blank = false
                    width = 0.5
                }
            }
        }
    }
}

private fun lerp(start: Double, end: Double, progress: Double) = start + (end - start) * progress
private val Color.kandy get() = org.jetbrains.kotlinx.kandy.util.color.Color.rgb(red, green, blue)

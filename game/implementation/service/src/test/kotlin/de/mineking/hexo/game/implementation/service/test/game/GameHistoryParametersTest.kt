package de.mineking.hexo.game.implementation.service.test.game

import de.mineking.hexo.game.implementation.service.game.MAX_GAME_HISTORY_PAGE_SIZE
import de.mineking.hexo.game.implementation.service.game.requirePageLimit
import de.mineking.hexo.game.implementation.service.game.toFinishedGameSelector
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.utils.types.limit
import io.ktor.http.Parameters
import io.ktor.server.plugins.BadRequestException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class GameHistoryParametersTest {
    private fun parameters(vararg values: Pair<String, String>) = Parameters.build {
        values.forEach { (name, value) -> append(name, value) }
    }

    @Test
    fun `limit is mandatory and bounded`() {
        assertFailsWith<BadRequestException> { parameters().toFinishedGameSelector() }
        listOf("", "0", "-1", "101", "2147483648", "one").forEach { value ->
            assertFailsWith<BadRequestException> { parameters("limit" to value).toFinishedGameSelector() }
        }
        listOf(1, MAX_GAME_HISTORY_PAGE_SIZE).forEach { limit ->
            assertEquals(limit, parameters("limit" to "$limit").toFinishedGameSelector().limit)
        }
    }

    @Test
    fun `offset and filter default independently of the required limit`() {
        val selector = parameters("limit" to "100").toFinishedGameSelector()
        assertEquals(0, selector.offset)
        assertNull(selector.filter?.rated)
    }

    @Test
    fun `valid pagination and rated filters are preserved`() {
        listOf("all" to null, "rated" to true, "unrated" to false).forEach { (value, rated) ->
            val selector = parameters("offset" to "125", "limit" to "25", "rated" to value).toFinishedGameSelector()
            assertEquals(125, selector.offset)
            assertEquals(25, selector.limit)
            assertEquals(rated, selector.filter?.rated)
        }
    }

    @Test
    fun `invalid offsets and filters are rejected`() {
        listOf("-1", "x", "2147483648").forEach { offset ->
            assertFailsWith<BadRequestException> {
                parameters("limit" to "100", "offset" to offset).toFinishedGameSelector()
            }
        }
        assertFailsWith<BadRequestException> {
            parameters("limit" to "100", "rated" to "unknown").toFinishedGameSelector()
        }
    }

    @Test
    fun `repository selectors also require a bounded page limit`() {
        val selector: FinishedGameSelector = FinishedGameSelector
        assertFailsWith<IllegalArgumentException> { selector.requirePageLimit() }
        assertFailsWith<IllegalArgumentException> { selector.limit(101).requirePageLimit() }
        assertEquals(100, selector.limit(100).requirePageLimit())
    }
}

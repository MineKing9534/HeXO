package de.mineking.hexo.game.implementation.service.test.game

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.game.implementation.protocol.FinishedGameDto
import de.mineking.hexo.game.implementation.protocol.GameMoveDto
import de.mineking.hexo.game.implementation.protocol.toSnapshot
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.implementation.service.game.StoredGameFinishReason
import de.mineking.hexo.game.implementation.service.game.initiatingPlayerId
import de.mineking.hexo.game.implementation.service.game.toDto
import de.mineking.hexo.game.implementation.service.game.toStoredMoves
import de.mineking.hexo.game.implementation.service.game.toStoredReason
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FinishedGameMove
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.SessionId
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class GameStorageMappingTest {
    private val player = mockk<Player> {
        every { id } returns PlayerId("player-1")
    }

    private data class ReasonCase(
        val reason: GameFinishReason,
        val stored: StoredGameFinishReason,
        val json: String,
        val dto: GameFinishReasonDto,
        val actor: PlayerId? = null,
    )

    private val cases = listOf(
        ReasonCase(
            GameFinishReason.Regular(6),
            StoredGameFinishReason.Regular(6),
            """{"type":"regular","length":6}""",
            GameFinishReasonDto.Regular(6),
        ),
        ReasonCase(
            GameFinishReason.Timeout,
            StoredGameFinishReason.Timeout,
            """{"type":"timeout"}""",
            GameFinishReasonDto.Timeout,
        ),
        ReasonCase(
            GameFinishReason.Surrender(player),
            StoredGameFinishReason.Surrender,
            """{"type":"surrender"}""",
            GameFinishReasonDto.Surrender(player.id),
            player.id,
        ),
        ReasonCase(
            GameFinishReason.Disconnect(player),
            StoredGameFinishReason.Disconnect,
            """{"type":"disconnect"}""",
            GameFinishReasonDto.Disconnect(player.id),
            player.id,
        ),
        ReasonCase(
            GameFinishReason.DrawAgreement,
            StoredGameFinishReason.DrawAgreement,
            """{"type":"draw"}""",
            GameFinishReasonDto.DrawAgreement,
        ),
        ReasonCase(
            GameFinishReason.Terminated,
            StoredGameFinishReason.Terminated,
            """{"type":"terminated"}""",
            GameFinishReasonDto.Terminated,
        ),
        ReasonCase(
            GameFinishReason.Abandoned,
            StoredGameFinishReason.Abandoned,
            """{"type":"abandoned"}""",
            GameFinishReasonDto.Abandoned,
        ),
        ReasonCase(
            GameFinishReason.Aborted(player),
            StoredGameFinishReason.Aborted,
            """{"type":"aborted"}""",
            GameFinishReasonDto.Aborted(player.id),
            player.id,
        ),
    )

    @Test
    fun `finished game protocol preserves its originating session`() {
        val sessionId = SessionId("session")
        val dto = FinishedGameDto(
            id = GameId("game"),
            sessionId = sessionId,
            startedAt = Instant.parse("2026-01-01T00:00:00Z"),
            options = object : GameOptions {
                override val mode = GameMode.Casual
                override val visibility = GameVisibility.Public
                override val timeControl = TimeControl.Unlimited
                override val firstPlayer = FirstPlayer.Host
            },
            result = GameResultDto(null, 10.seconds, GameFinishReasonDto.Terminated),
            players = emptyList(),
            moves = emptyList(),
        )
        val restored = Json.decodeFromString<FinishedGameDto>(Json.encodeToString(dto))
        assertEquals(sessionId, restored.sessionId)
        assertEquals(sessionId, restored.toSnapshot().sessionId)
    }

    @Test
    fun `stored reasons roundtrip with exact player-free JSON and separate actor`() {
        cases.forEach { case ->
            val stored = case.reason.toStoredReason()
            assertEquals(case.stored, stored)
            assertEquals(case.actor, case.reason.initiatingPlayerId)
            assertEquals(case.json, Json.encodeToString<StoredGameFinishReason>(stored))
            assertEquals(stored, Json.decodeFromString<StoredGameFinishReason>(case.json))
        }
    }

    @Test
    fun `stored reasons restore protocol reasons using the separate actor`() {
        cases.forEach { case ->
            val restored = Json.decodeFromString<StoredGameFinishReason>(case.json)
            assertEquals(case.dto, restored.toDto(case.actor))
        }
    }

    @Test
    fun `stored move JSON preserves list order player coordinates and timestamps`() {
        val firstTime = Instant.parse("2026-01-01T00:00:02Z")
        val secondTime = Instant.parse("2026-01-01T00:00:01.123456789Z")
        val moves = listOf(
            FinishedGameMove(CellCoordinate(-2, 3), player, firstTime),
            FinishedGameMove(CellCoordinate(4, -5), player, secondTime),
        )
        val stored = moves.toStoredMoves(setOf(player.id))
        assertEquals(listOf(
            GameMoveDto(player.id, CellCoordinate(-2, 3), firstTime),
            GameMoveDto(player.id, CellCoordinate(4, -5), secondTime),
        ), stored)
        assertEquals(stored, Json.decodeFromString<List<GameMoveDto>>(Json.encodeToString(stored)))
    }

    @Test
    fun `games without moves store an empty JSON array`() {
        val stored = emptyList<FinishedGameMove>().toStoredMoves(emptySet())
        assertEquals("[]", Json.encodeToString(stored))
        assertEquals(stored, Json.decodeFromString<List<GameMoveDto>>("[]"))
    }

    @Test
    fun `stored moves must reference players in the game`() {
        val moves = listOf(FinishedGameMove(CellCoordinate(0, 0), player, Instant.parse("2026-01-01T00:00:00Z")))
        assertFailsWith<IllegalArgumentException> { moves.toStoredMoves(setOf(PlayerId("other-game-player"))) }
    }

    @Test
    fun `actor-dependent reasons require an initiating player`() {
        listOf(
            StoredGameFinishReason.Surrender,
            StoredGameFinishReason.Disconnect,
            StoredGameFinishReason.Aborted,
        ).forEach { reason ->
            assertFailsWith<IllegalArgumentException> { reason.toDto(null) }
        }
    }
}

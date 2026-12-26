package de.mineking.hexo.game.implementation.client.session.test

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.implementation.client.AuthenticationControllerFactory
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.HmdHttpClient
import de.mineking.hexo.game.implementation.client.session.BaseSessionImpl
import de.mineking.hexo.game.implementation.client.session.SessionSnapshotImpl
import de.mineking.hexo.game.implementation.client.session.preferSessionSnapshot
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.MutableSessionChat
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionState
import io.ktor.client.HttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.time.Instant

class HmdSessionSnapshotPreferenceTest {
    @Test
    fun `newer lobby summaries replace cached full sessions and retain revision ordering`() {
        val client = HmdApiClient(
            client = HmdHttpClient("http://localhost", HttpClient(), enableSocket = false),
            authenticationController = AuthenticationControllerFactory.None,
        )
        try {
            val original = sessionDto()
            val full = object : BaseSessionImpl(client, original) {
                override val players = SessionSnapshotImpl.of(client, original).players
                override val state = object : SessionState.Detailed.Lobby {
                    override val readyPlayers = emptyList<SessionPlayer>()
                }
                override val chat: MutableSessionChat? = null
            }
            val sameRevision = SessionSnapshotImpl.of(client, original.toSummary())
            assertSame(full, preferSessionSnapshot(full, sameRevision))

            val removedPlayer = original.copy(revision = 2, players = original.players.take(1))
            val newer = SessionSnapshotImpl.of(client, removedPlayer.toSummary())
            val preferred = preferSessionSnapshot(full, newer)
            assertSame(newer, preferred)
            assertEquals(listOf(original.players.first().id), preferred.players.map { it.id })
            assertSame(newer, preferSessionSnapshot(newer, sameRevision))
            assertSame(newer, preferSessionSnapshot(newer, full))

            val changedAccess = SessionSnapshotImpl.of(client, original.toSummary().copy(access = SessionAccessDto.Joinable))
            assertSame(changedAccess, preferSessionSnapshot(full, changedAccess))
        } finally {
            client.close()
        }
    }

    private fun sessionDto() = SessionDto(
        id = SessionId("session"),
        options = object : GameOptions {
            override val mode = GameMode.Casual
            override val visibility = GameVisibility.Public
            override val timeControl = TimeControl.Unlimited
            override val firstPlayer = FirstPlayer.Host
        },
        createdAt = Instant.fromEpochMilliseconds(0),
        startedAt = null,
        revision = 1,
        state = SessionStateDto.Lobby(readyPlayerIds = emptyList()),
        players = CellOwner.entries.mapIndexed { index, color ->
            SessionPlayerDto(
                id = PlayerId("player-$index"),
                profile = ProfileReferenceDto(null, null, "Player $index", null),
                connectionStatus = SessionPlayerConnectionStatusDto.Connected,
                clock = null,
                color = color,
            )
        },
        game = null,
        access = SessionAccessDto.Spectator,
        chat = SessionChatDto(),
    )
}

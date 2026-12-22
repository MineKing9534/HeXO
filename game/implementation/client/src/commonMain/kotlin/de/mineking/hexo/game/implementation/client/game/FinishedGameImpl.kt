package de.mineking.hexo.game.implementation.client.game

import de.mineking.hexo.board.toGamePosition
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.protocol.FinishedGameDto
import de.mineking.hexo.game.implementation.protocol.FinishedGamePlayerDto
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.toSnapshot
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.game.FinishedGame
import de.mineking.hexo.game.model.game.FinishedGameMove
import de.mineking.hexo.game.model.game.FinishedGamePlayer
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.SessionReference
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.orThrow

internal open class FinishedGameSnapshotImpl(
    private val client: HmdApiClient,
    dto: FinishedGameSnapshotDto,
) : FinishedGameSnapshot {
    protected fun getPlayerById(id: PlayerId) = players.first { it.id == id }

    override val id = dto.id
    override val provider = DataProvider.HMD
    override val session = SessionReference(client.sessionRepository, dto.sessionId)
    override val url = client.finishedGameRepository.urlOf(id)
    override val startedAt = dto.startedAt
    override val options = dto.options
    override val moveCount = dto.moveCount
    override val tournament = null

    override val players: List<FinishedGamePlayer> = dto.players.map { FinishedGamePlayerImpl(client, it) }
    override val result = dto.result.toModel(::getPlayerById)

    override suspend fun withPosition() = client.finishedGameRepository.getGame(id)
        .orThrow { EntityNotFoundException() }
}

internal class FinishedGameImpl(client: HmdApiClient, dto: FinishedGameDto) : FinishedGameSnapshotImpl(client, dto.toSnapshot()), FinishedGame {
    override val position = dto.moves.map {
        FinishedGameMove(it.coordinate, getPlayerById(it.player), it.timestamp)
    }.toGamePosition()

    override suspend fun withPosition() = this
}

private class FinishedGamePlayerImpl(client: HmdApiClient, dto: FinishedGamePlayerDto) : AbstractPlayerImpl(client, dto), FinishedGamePlayer {
    override val eloChange = null
}

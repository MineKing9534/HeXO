package de.mineking.hexo.game.implementation.service.game

import de.mineking.hexo.database.DatabaseManager
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.database.select
import de.mineking.hexo.database.throwOnDatabaseError
import de.mineking.hexo.game.implementation.protocol.FinishedGameDto
import de.mineking.hexo.game.implementation.protocol.FinishedGamePlayerDto
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.GameMoveDto
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.types.GameModeDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.implementation.protocol.types.toDto
import de.mineking.hexo.game.implementation.service.profile.ProfileStatisticsTable
import de.mineking.hexo.game.implementation.service.profile.ProfileTable
import de.mineking.hexo.game.model.game.FinishedGameMove
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameNotFoundError
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameQueryError
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileNotFoundError
import de.mineking.hexo.game.model.profile.ProfileQueryError
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.utils.types.QueryResultDto
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.CustomFunction
import org.jetbrains.exposed.v1.core.ExpressionWithColumnType
import org.jetbrains.exposed.v1.core.IntegerColumnType
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.inSubQuery
import org.jetbrains.exposed.v1.core.innerJoin
import org.jetbrains.exposed.v1.core.plus
import kotlin.time.Instant

internal const val MAX_GAME_HISTORY_PAGE_SIZE = 100

private fun greatest(left: ExpressionWithColumnType<Int>, right: ExpressionWithColumnType<Int>) =
    CustomFunction("GREATEST", IntegerColumnType(), left, right)

internal fun FinishedGameSelector.requirePageLimit(): Int {
    val limit = requireNotNull(limit) { "A history page limit is required" }
    require(limit in 1..MAX_GAME_HISTORY_PAGE_SIZE) { "History page limit must be between 1 and $MAX_GAME_HISTORY_PAGE_SIZE" }
    return limit
}

internal fun List<FinishedGameMove>.toStoredMoves(playerIds: Set<PlayerId>): List<GameMoveDto> = map { move ->
    require(move.player.id in playerIds) { "Every move must reference a player in the game" }
    GameMoveDto(player = move.player.id, coordinate = move.coordinate, timestamp = move.timestamp)
}

internal fun profileWinResults(players: List<SessionPlayer>, winnerId: PlayerId?): Map<ProfileId, Boolean> {
    val results = mutableMapOf<ProfileId, Boolean>()
    for (player in players) {
        val profileId = player.profile.reference?.id ?: continue
        results[profileId] = (results[profileId] ?: false) || player.id == winnerId
    }
    return results
}

class GameRepository(private val database: DatabaseManager) {
    suspend fun recordGame(
        id: GameId,
        sessionId: SessionId,
        startedAt: Instant,
        options: GameOptions,
        result: GameResult,
        players: List<SessionPlayer>,
        moves: List<FinishedGameMove>,
    ) = database.transaction(readOnly = false) {
        check(options.mode is GameMode.Casual || options.mode is GameMode.Testing)
        val storedMoves = moves.toStoredMoves(players.map { it.id }.toSet())

        insertGame(id, sessionId, startedAt, options, storedMoves)
        insertGamePlayers(id, players)

        if (options.mode !is GameMode.Testing) updateProfileStatistics(players, result.winner?.id)

        insertGameCompletion(id, startedAt, result)
    }.throwOnDatabaseError()

    private suspend fun Transaction.insertGame(
        id: GameId,
        sessionId: SessionId,
        startedAt: Instant,
        options: GameOptions,
        moves: List<GameMoveDto>,
    ) {
        GameTable.insert {
            this[GameTable.id] = id
            this[GameTable.sessionId] = sessionId
            this[GameTable.startedAt] = startedAt
            this[GameTable.public] = options.visibility == GameVisibility.Public
            this[GameTable.mode] = options.mode.toDto()
            this[GameTable.timeControl] = options.timeControl
            this[GameTable.firstPlayer] = options.firstPlayer
            this[GameTable.moves] = moves
            this[GameTable.moveCount] = moves.size
        }.execute()
    }

    private suspend fun Transaction.insertGamePlayers(id: GameId, players: List<SessionPlayer>) {
        GamePlayerTable.batchInsert(players) { player ->
            check(player.elo == null)
            check(player.tournamentMatchWins == null)

            this[GamePlayerTable.gameId] = id
            this[GamePlayerTable.playerId] = player.id
            this[GamePlayerTable.profileId] = player.profile.reference?.id
            this[GamePlayerTable.displayName] = player.profile.displayName
            this[GamePlayerTable.avatarUrl] = player.profile.avatarUrl
            this[GamePlayerTable.discordId] = player.profile.discordId
            this[GamePlayerTable.color] = player.color
        }
    }

    private suspend fun Transaction.updateProfileStatistics(players: List<SessionPlayer>, winnerId: PlayerId?) {
        profileWinResults(players, winnerId).entries
            .sortedBy { it.key.value } // Stable order to prevent deadlock
            .forEach { (profileId, won) ->
                updateProfileStatistics(profileId, won)
            }
    }

    private suspend fun Transaction.updateProfileStatistics(profileId: ProfileId, won: Boolean) {
        ProfileStatisticsTable.update(where = ProfileStatisticsTable.id eq profileId) {
            this[ProfileStatisticsTable.totalGames] = ProfileStatisticsTable.totalGames + 1
            if (won) {
                this[ProfileStatisticsTable.totalGamesWon] = ProfileStatisticsTable.totalGamesWon + 1
                this[ProfileStatisticsTable.currentWinStreak] = ProfileStatisticsTable.currentWinStreak + 1
                this[ProfileStatisticsTable.longestWinStreak] = greatest(
                    ProfileStatisticsTable.longestWinStreak,
                    ProfileStatisticsTable.currentWinStreak + 1,
                )
            } else {
                this[ProfileStatisticsTable.currentWinStreak] = 0
            }
        }.execute()
    }

    private suspend fun Transaction.insertGameCompletion(id: GameId, startedAt: Instant, result: GameResult) {
        GameCompletionTable.insert {
            this[GameCompletionTable.gameId] = id
            this[GameCompletionTable.finishedAt] = startedAt + result.duration
            this[GameCompletionTable.reason] = result.reason.toStoredReason()
            this[GameCompletionTable.winnerId] = result.winner?.id
            this[GameCompletionTable.initiatingPlayerId] = result.reason.initiatingPlayerId
        }.execute()
    }

    suspend fun getGame(id: GameId): Result<FinishedGameDto, GameQueryError> = database.transaction(readOnly = true) {
        val game = completedGames.select()
            .where(GameTable.id eq id)
            .execute()
            .firstOrNull()
            ?: return@transaction Result.Error(GameNotFoundError)

        val players = GamePlayerTable.select()
            .where(GamePlayerTable.gameId eq id)
            .order(GamePlayerTable.color to SortOrder.ASC)
            .execute()
            .map { it.toPlayerDto() }
            .toList()
        Result.Success(FinishedGameDto(
            id = id,
            sessionId = game[GameTable.sessionId],
            startedAt = game[GameTable.startedAt],
            options = game.toOptions(),
            result = game.toResultDto(),
            players = players,
            moves = game[GameTable.moves],
        ))
    }.throwOnDatabaseError()

    suspend fun getSessionHistory(id: SessionId): List<FinishedGameSnapshotDto> = database.transaction(readOnly = true) {
        getHistory(GameTable.sessionId eq id).entries
    }.throwOnDatabaseError()

    suspend fun getGlobalHistory(selector: FinishedGameSelector) = database.transaction(readOnly = true) {
        val limit = selector.requirePageLimit()

        // HMD does not record rated games.
        if (selector.filter?.rated == true) return@transaction QueryResultDto.Empty

        getHistory((GameTable.public eq true) and (GameTable.mode eq GameModeDto.Casual), selector.offset, limit)
    }.throwOnDatabaseError()

    suspend fun getProfileHistory(
        profile: ProfileId,
        selector: FinishedGameSelector,
    ): Result<QueryResultDto<FinishedGameSnapshotDto>, ProfileQueryError> = database.transaction(readOnly = true) {
        val limit = selector.requirePageLimit()
        val exists = ProfileTable.select(ProfileTable.id)
            .where(ProfileTable.id eq profile)
            .execute()
            .firstOrNull() != null
        if (!exists) return@transaction Result.Error(ProfileNotFoundError)

        // HMD does not record rated games.
        if (selector.filter?.rated == true) return@transaction Result.Success(QueryResultDto.Empty)

        val membership = GamePlayerTable.select(GamePlayerTable.gameId)
            .where(GamePlayerTable.profileId eq profile)
            .createQuery()

        Result.Success(getHistory(
            condition = (GameTable.public eq true) and (GameTable.mode eq GameModeDto.Casual) and (GameTable.id inSubQuery membership),
            offset = selector.offset,
            limit = limit,
        ))
    }.throwOnDatabaseError()

    private val completedGames
        get() = GameTable.innerJoin(GameCompletionTable, onColumn = { GameTable.id }, otherColumn = { GameCompletionTable.gameId })

    context(_: Transaction)
    private suspend fun getHistory(
        condition: Op<Boolean>,
        offset: Int? = null,
        limit: Int? = null,
    ): QueryResultDto<FinishedGameSnapshotDto> {
        val columns = GameTable.columns.filterNot { it == GameTable.moves } + GameCompletionTable.columns
        val query = completedGames.select(columns).where(condition)

        val totalCount = if (offset != null || limit != null) query.count() else null
        val games = query.order(GameCompletionTable.finishedAt to SortOrder.DESC, GameTable.id to SortOrder.DESC)
            .offset(offset)
            .limit(limit)
            .execute()
            .toList()

        return QueryResultDto(games.toSnapshots(), totalCount ?: games.size)
    }

    context(_: Transaction)
    private suspend fun List<ResultRow>.toSnapshots(): List<FinishedGameSnapshotDto> {
        if (isEmpty()) return emptyList()

        val ids = map { it[GameTable.id] }
        val players = GamePlayerTable.select()
            .where(GamePlayerTable.gameId inList ids)
            .order(GamePlayerTable.color to SortOrder.ASC)
            .execute()
            .toList()
            .groupBy { it[GamePlayerTable.gameId].value }

        return map { game ->
            FinishedGameSnapshotDto(
                id = game[GameTable.id].value,
                sessionId = game[GameTable.sessionId],
                startedAt = game[GameTable.startedAt],
                options = game.toOptions(),
                result = game.toResultDto(),
                players = players[game[GameTable.id].value].orEmpty().map { it.toPlayerDto() },
                moveCount = game[GameTable.moveCount],
            )
        }
    }

    private fun ResultRow.toPlayerDto() = FinishedGamePlayerDto(
        id = this[GamePlayerTable.playerId],
        profile = ProfileReferenceDto(
            id = this[GamePlayerTable.profileId]?.value,
            discordId = this[GamePlayerTable.discordId],
            displayName = this[GamePlayerTable.displayName],
            avatarUrl = this[GamePlayerTable.avatarUrl],
        ),
        color = this[GamePlayerTable.color],
    )

    private fun ResultRow.toOptions() = object : GameOptions {
        override val mode = this@toOptions[GameTable.mode].model
        override val visibility = if (this@toOptions[GameTable.public]) GameVisibility.Public else GameVisibility.Private
        override val timeControl = this@toOptions[GameTable.timeControl]
        override val firstPlayer = this@toOptions[GameTable.firstPlayer]
    }

    private fun ResultRow.toResultDto() = GameResultDto(
        winnerId = this[GameCompletionTable.winnerId],
        duration = this[GameCompletionTable.finishedAt] - this[GameTable.startedAt],
        reason = this[GameCompletionTable.reason].toDto(this[GameCompletionTable.initiatingPlayerId]),
    )
}

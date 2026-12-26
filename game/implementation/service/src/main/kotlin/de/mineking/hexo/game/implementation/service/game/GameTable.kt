package de.mineking.hexo.game.implementation.service.game

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.database.NanoId
import de.mineking.hexo.database.NanoIdTable
import de.mineking.hexo.discord.database.discordUserIdColumn
import de.mineking.hexo.game.implementation.protocol.GameMoveDto
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameModeDto
import de.mineking.hexo.game.implementation.protocol.types.TimeControlSerializer
import de.mineking.hexo.game.implementation.service.profile.ProfileTable
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.SessionId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp
import org.jetbrains.exposed.v1.json.json
import org.jetbrains.exposed.v1.json.jsonb

object GameTable : NanoIdTable<GameId>("games", prefix = "g") {
    override fun NanoId.wrapId() = GameId(value)
    override fun GameId.unwrapId() = NanoId(value)

    val sessionId = text("session_id").transform(::SessionId, SessionId::value).index()
    val startedAt = timestamp("started_at")
    val public = bool("public")
    val mode = jsonb<GameModeDto>("mode", Json, GameModeDto.serializer()).default(GameModeDto.Casual)
    val timeControl = json<TimeControl>("time_control", Json, TimeControlSerializer)
    val firstPlayer = enumerationByName<FirstPlayer>("first_player", 16).default(FirstPlayer.Host)
    val moves = json<List<GameMoveDto>>("moves", Json)
    val moveCount = integer("move_count")
}

internal object GamePlayerTable : Table("game_players") {
    val gameId = reference("game_id", GameTable.id, onDelete = ReferenceOption.CASCADE)
    val playerId = text("player_id").transform(::PlayerId, PlayerId::value)
    val profileId = reference("profile_id", ProfileTable, onDelete = ReferenceOption.SET_NULL).nullable()
    val displayName = text("display_name")
    val avatarUrl = text("avatar_url").nullable()
    val discordId = discordUserIdColumn("discord_id").nullable()
    val color = enumerationByName<CellOwner>("color", 1)

    override val primaryKey = PrimaryKey(gameId, playerId)

    init {
        uniqueIndex(gameId, color)
        index(isUnique = false, profileId, gameId)
    }
}

internal object GameCompletionTable : Table("game_completions") {
    val gameId = reference("game_id", GameTable.id, onDelete = ReferenceOption.CASCADE)
    val finishedAt = timestamp("finished_at")
    val reason = json<StoredGameFinishReason>("reason", Json)
    val winnerId = text("winner_id").transform(::PlayerId, PlayerId::value).nullable()
    val initiatingPlayerId = text("initiating_player_id").transform(::PlayerId, PlayerId::value).nullable()

    override val primaryKey = PrimaryKey(gameId)

    init {
        foreignKey(
            gameId to GamePlayerTable.gameId,
            winnerId to GamePlayerTable.playerId,
            name = "fk_game_completions_winner",
        )
        foreignKey(
            gameId to GamePlayerTable.gameId,
            initiatingPlayerId to GamePlayerTable.playerId,
            name = "fk_game_completions_initiating_player",
        )
    }
}

@Serializable
internal sealed interface StoredGameFinishReason {
    @Serializable
    @SerialName("regular")
    data class Regular(val length: Int) : StoredGameFinishReason

    @Serializable
    @SerialName("timeout")
    data object Timeout : StoredGameFinishReason

    @Serializable
    @SerialName("surrender")
    data object Surrender : StoredGameFinishReason

    @Serializable
    @SerialName("disconnect")
    data object Disconnect : StoredGameFinishReason

    @Serializable
    @SerialName("draw")
    data object DrawAgreement : StoredGameFinishReason

    @Serializable
    @SerialName("terminated")
    data object Terminated : StoredGameFinishReason

    @Serializable
    @SerialName("abandoned")
    data object Abandoned : StoredGameFinishReason

    @Serializable
    @SerialName("aborted")
    data object Aborted : StoredGameFinishReason
}

internal fun GameFinishReason.toStoredReason(): StoredGameFinishReason = when (this) {
    is GameFinishReason.Regular -> StoredGameFinishReason.Regular(length)
    is GameFinishReason.Timeout -> StoredGameFinishReason.Timeout
    is GameFinishReason.Surrender -> StoredGameFinishReason.Surrender
    is GameFinishReason.Disconnect -> StoredGameFinishReason.Disconnect
    is GameFinishReason.DrawAgreement -> StoredGameFinishReason.DrawAgreement
    is GameFinishReason.Terminated -> StoredGameFinishReason.Terminated
    is GameFinishReason.Abandoned -> StoredGameFinishReason.Abandoned
    is GameFinishReason.Aborted -> StoredGameFinishReason.Aborted
}

internal fun StoredGameFinishReason.toDto(initiatingPlayerId: PlayerId?): GameFinishReasonDto = when (this) {
    is StoredGameFinishReason.Regular -> GameFinishReasonDto.Regular(length)
    StoredGameFinishReason.Timeout -> GameFinishReasonDto.Timeout
    StoredGameFinishReason.Surrender -> GameFinishReasonDto.Surrender(requireNotNull(initiatingPlayerId))
    StoredGameFinishReason.Disconnect -> GameFinishReasonDto.Disconnect(requireNotNull(initiatingPlayerId))
    StoredGameFinishReason.DrawAgreement -> GameFinishReasonDto.DrawAgreement
    StoredGameFinishReason.Terminated -> GameFinishReasonDto.Terminated
    StoredGameFinishReason.Abandoned -> GameFinishReasonDto.Abandoned
    StoredGameFinishReason.Aborted -> GameFinishReasonDto.Aborted(requireNotNull(initiatingPlayerId))
}

internal val GameFinishReason.initiatingPlayerId
    get() = when (this) {
        is GameFinishReason.Surrender -> surrenderingPlayer.id
        is GameFinishReason.Disconnect -> disconnectedPlayer.id
        is GameFinishReason.Aborted -> abortingPlayer.id
        else -> null
    }

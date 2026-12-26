@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.game.implementation.protocol.types

import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.time.Duration

@Serializable
private sealed interface TimeControlDto {
    @Transient
    val model: TimeControl

    @Serializable
    @SerialName("unlimited")
    data object Unlimited : TimeControlDto {
        @Transient
        override val model = TimeControl.Unlimited
    }

    @Serializable
    @SerialName("turn")
    data class Turn(
        val turnTime: Duration,
    ) : TimeControlDto {
        @Transient
        override val model = TimeControl.Turn(turnTime)
    }

    @Serializable
    @SerialName("match")
    data class Match(
        val mainTime: Duration,
        val increment: Duration,
    ) : TimeControlDto {
        @Transient
        override val model = TimeControl.Match(mainTime, increment)
    }
}

private fun TimeControl.toDto() = when (this) {
    is TimeControl.Unlimited -> TimeControlDto.Unlimited
    is TimeControl.Turn -> TimeControlDto.Turn(turnTime)
    is TimeControl.Match -> TimeControlDto.Match(mainTime, increment)
}

object TimeControlSerializer : KSerializer<TimeControl> {
    private val delegate = TimeControlDto.serializer()

    override val descriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: TimeControl) = delegate.serialize(encoder, value.toDto())
    override fun deserialize(decoder: Decoder) = delegate.deserialize(decoder).model
}

@Serializable
private data class GameOptionsDto(
    override val mode: @Serializable(with = GameModeSerializer::class) GameMode,
    override val visibility: GameVisibility,
    override val timeControl: @Serializable(with = TimeControlSerializer::class) TimeControl,
    override val firstPlayer: FirstPlayer = FirstPlayer.Host,
) : GameOptions

private object GameModeSerializer : KSerializer<GameMode> {
    private val delegate = GameModeDto.serializer()
    override val descriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder) = delegate.deserialize(decoder).model
    override fun serialize(encoder: Encoder, value: GameMode) = delegate.serialize(encoder, value.toDto())
}

@Serializable
sealed interface GameModeDto {
    val model: GameMode

    @Serializable
    @SerialName("casual")
    data object Casual : GameModeDto {
        override val model = GameMode.Casual
    }

    @Serializable
    @SerialName("testing")
    data object Testing : GameModeDto {
        override val model = GameMode.Testing
    }
}

fun GameMode.toDto(): GameModeDto = when (this) {
    is GameMode.Casual -> GameModeDto.Casual
    is GameMode.Testing -> GameModeDto.Testing
    else -> throw UnsupportedOperationException("HMD protocol does not support this game mode")
}

private fun GameOptions.toDto(): GameOptionsDto {
    return GameOptionsDto(
        mode = mode,
        visibility = visibility,
        timeControl = timeControl,
        firstPlayer = firstPlayer,
    )
}

object GameOptionsSerializer : KSerializer<GameOptions> {
    private val delegate = GameOptionsDto.serializer()

    override val descriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: GameOptions) = delegate.serialize(encoder, value.toDto())
    override fun deserialize(decoder: Decoder): GameOptions = delegate.deserialize(decoder)
}

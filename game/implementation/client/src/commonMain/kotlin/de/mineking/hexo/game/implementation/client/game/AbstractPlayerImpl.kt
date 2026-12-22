package de.mineking.hexo.game.implementation.client.game

import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.protocol.PlayerDto
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.profile.ProfileReference
import de.mineking.hexo.game.model.profile.ProfileSnapshot

internal abstract class AbstractPlayerImpl(client: HmdApiClient, dto: PlayerDto) : Player {
    override val id = dto.id
    override val profile = ProfileSnapshot(
        reference = dto.profile.id?.let { ProfileReference(client.profileRepository, client.finishedGameRepository, it) },
        discordId = dto.profile.discordId,
        displayName = dto.profile.displayName,
        avatarUrl = dto.profile.avatarUrl,
    )
    override val color = dto.color
    override val elo: Int? = null
    override val tournamentMatchWins: Int? = null
}

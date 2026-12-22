package de.mineking.hexo.game.implementation.client.profile

import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.protocol.ProfileDto
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.game.model.profile.ProfileStatistics
import de.mineking.hexo.game.model.profile.ProfileWithStatistics
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.orThrow

internal class ProfileImpl(
    private val client: HmdApiClient,
    private val dto: ProfileDto,
) : Profile {
    override val id = dto.id
    override val provider = DataProvider.HMD
    override val discordId = dto.discordId
    override val url = client.profileRepository.urlOf(id)
    override val displayName = dto.displayName
    override val avatarUrl = dto.avatarUrl
    override val registeredAt = dto.registeredAt

    override suspend fun retrieveStatistics(forceUpdate: Boolean) = dto.statistics ?: client.profileRepository.getProfileStatistics(id)
        .orThrow { EntityNotFoundException() }

    override suspend fun withStatistics(forceUpdate: Boolean) = ProfileWithStatisticsImpl(client, dto, retrieveStatistics())

    override suspend fun retrieveGames(selector: FinishedGameSelector) = client.finishedGameRepository.getProfileHistory(id, selector)
        .orThrow { EntityNotFoundException() }
}

internal class ProfileWithStatisticsImpl(
    private val client: HmdApiClient,
    private val dto: ProfileDto,
    override val statistics: ProfileStatistics,
) : ProfileWithStatistics, Profile by ProfileImpl(client, dto) {
    override suspend fun retrieveStatistics(forceUpdate: Boolean): ProfileStatistics {
        if (!forceUpdate) return statistics

        return client.profileRepository
            .getProfileStatistics(id)
            .orThrow { EntityNotFoundException() }
    }
}

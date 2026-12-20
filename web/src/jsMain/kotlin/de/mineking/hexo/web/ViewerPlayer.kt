package de.mineking.hexo.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.utils.types.EntityState

@Composable
internal fun rememberViewerPlayerId(players: List<Player>, joinedPlayer: Player? = null): PlayerId? {
    if (joinedPlayer != null) return joinedPlayer.id
    val state = rememberHmdRepositories()?.profileRepository?.currentProfile?.collectAsState()?.value
    val currentProfile = (state as? EntityState.Data)?.value
    return players.firstOrNull { it.profile.belongsTo(currentProfile) }?.id
}

private fun ProfileSnapshot.belongsTo(current: Profile?): Boolean {
    if (current == null) return false
    if (discordId != null && current.discordId != null) return discordId == current.discordId
    return reference?.id == current.id
}

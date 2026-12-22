@file:Suppress("MatchingDeclarationName", "Filename")

package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.model.game.PlayerId

interface PlayerDto {
    val id: PlayerId
    val profile: ProfileReferenceDto
    val color: CellOwner
}

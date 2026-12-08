package de.mineking.hexo.game.implementation.service

import de.mineking.hexo.database.Migration
import de.mineking.hexo.database.RegisterMigration
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.database.remapNanoIdPrefix
import de.mineking.hexo.game.implementation.service.auth.AuthSessionTable
import de.mineking.hexo.game.implementation.service.auth.PrincipalTable
import de.mineking.hexo.game.implementation.service.game.GameCompletionTable
import de.mineking.hexo.game.implementation.service.game.GamePlayerTable
import de.mineking.hexo.game.implementation.service.game.GameTable
import de.mineking.hexo.game.implementation.service.profile.ProfileStatisticsTable
import de.mineking.hexo.game.implementation.service.profile.ProfileTable

@RegisterMigration
class GameServiceMigration : Migration {
    override suspend fun Transaction.migrate() {
        remapNanoIdPrefix(ProfileTable, prefix = "p", size = 8)
        migrate(ProfileTable)
        migrate(ProfileStatisticsTable)

        remapNanoIdPrefix(PrincipalTable, prefix = "i", size = 8)
        migrate(PrincipalTable)
        migrate(AuthSessionTable)

        migrate(GameTable)
        migrate(GamePlayerTable)
        migrate(GameCompletionTable)

        exec("create extension if not exists pg_trgm;")
    }
}

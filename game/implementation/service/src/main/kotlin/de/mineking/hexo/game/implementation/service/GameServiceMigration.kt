package de.mineking.hexo.game.implementation.service

import de.mineking.hexo.database.Migration
import de.mineking.hexo.database.NanoIdConfig
import de.mineking.hexo.database.RegisterMigration
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.database.remapNanoIdLength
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
        remapNanoIdPrefix(ProfileTable, prefix = "p", size = NanoIdConfig.Medium.size)
        migrate(ProfileTable)
        migrate(ProfileStatisticsTable)

        remapNanoIdPrefix(PrincipalTable, prefix = "i", size = NanoIdConfig.Medium.size)
        remapNanoIdLength(
            PrincipalTable,
            prefix = "i",
            oldLength = "i".length + NanoIdConfig.Medium.size,
            newConfig = NanoIdConfig.Long,
        )

        migrate(PrincipalTable)
        migrate(AuthSessionTable)

        remapNanoIdPrefix(GameTable, prefix = "g", size = NanoIdConfig.Medium.size)
        remapNanoIdLength(
            GameTable,
            prefix = "g",
            oldLength = "g".length + NanoIdConfig.Medium.size,
            newConfig = NanoIdConfig.Long,
        )

        migrate(GameTable)
        migrate(GamePlayerTable)
        migrate(GameCompletionTable)

        exec("create extension if not exists pg_trgm;")
    }
}

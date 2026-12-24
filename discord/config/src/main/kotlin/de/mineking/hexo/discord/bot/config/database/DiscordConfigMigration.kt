package de.mineking.hexo.discord.bot.config.database

import de.mineking.hexo.database.Migration
import de.mineking.hexo.database.NanoIdConfig
import de.mineking.hexo.database.RegisterMigration
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.database.remapNanoIdLength
import de.mineking.hexo.database.remapNanoIdPrefix

@RegisterMigration
class DiscordConfigMigration : Migration {
    override suspend fun Transaction.migrate() {
        remapNanoIdPrefix(ThemeDataTable, prefix = "t", size = NanoIdConfig.Medium.size)
        // Re-key persisted IDs to the longer NanoID payload while preserving foreign-key relationships.
        remapNanoIdLength(
            ThemeDataTable,
            prefix = "t",
            oldLength = "t".length + NanoIdConfig.Medium.size,
            newConfig = NanoIdConfig.Long,
        )
        migrate(ThemeDataTable)
        migrate(UserThemeTable)
    }
}

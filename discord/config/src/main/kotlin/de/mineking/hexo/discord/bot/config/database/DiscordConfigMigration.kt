package de.mineking.hexo.discord.bot.config.database

import de.mineking.hexo.database.Migration
import de.mineking.hexo.database.RegisterMigration
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.database.remapNanoIdPrefix

@RegisterMigration
class DiscordConfigMigration : Migration {
    override suspend fun Transaction.migrate() {
        remapNanoIdPrefix(ThemeDataTable, prefix = "t", size = 8)
        migrate(ThemeDataTable)
        migrate(UserThemeTable)
    }
}

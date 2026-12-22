package de.mineking.hexo.database

import org.jetbrains.exposed.v1.core.dao.id.IdTable
import org.jetbrains.exposed.v1.core.like
import io.viascom.nanoid.NanoId as NanoIdGenerator

@JvmInline
value class NanoId(val value: String) {
    companion object {
        fun generate(
            prefix: String,
            config: NanoIdConfig = NanoIdConfig.Default,
        ) = NanoId(prefix + NanoIdGenerator.generate(config.size, config.alphabet))
    }
}

data class NanoIdConfig(
    val size: Int,
    val alphabet: String,
) {
    companion object {
        val Default = NanoIdConfig(
            size = 8,
            alphabet = "0123456789abcdefghijklmnopqrstuvwxyz",
        )
    }
}

abstract class NanoIdTable<T : Any>(
    name: String,
    idColumnName: String = "id",
    private val prefix: String,
    private val config: NanoIdConfig = NanoIdConfig.Default,
) : IdTable<T>(name) {
    protected abstract fun NanoId.wrapId(): T
    protected abstract fun T.unwrapId(): NanoId

    fun generateId() = NanoId.generate(prefix, config).wrapId()

    final override val id = varchar(idColumnName, config.size + prefix.length)
        .check { it.like("$prefix%") }
        .transform(wrap = { NanoId(it).wrapId() }, unwrap = { it.unwrapId().value })
        .clientDefault { generateId() }
        .entityId()

    final override val primaryKey = PrimaryKey(id)
}

/** Remaps NanoIds of [size] characters and their foreign keys; safe to rerun before table creation. */
suspend fun Transaction.remapNanoIdPrefix(
    table: NanoIdTable<*>,
    prefix: String,
    size: Int,
) {
    require(prefix.isNotEmpty()) { "NanoId prefix must not be empty" }
    require(size > 0) { "NanoId size must be positive" }

    exec(table.nanoIdPrefixRemapSql(prefix, size))
}

private fun NanoIdTable<*>.nanoIdPrefixRemapSql(prefix: String, size: Int): String {
    val sqlTableName = tableName.split('.').joinToString(".") { "\"${it.replace("\"", "\"\"")}\"" }
        .replace("'", "''")
    val sqlIdColumn = id.name.replace("'", "''")
    val sqlPrefix = prefix.replace("'", "''")
    val remapColumn = nanoIdColumnRemapSql(size, prefix.length + size)

    // language=sql
    return $$"""
        DO $remap$
        DECLARE
            target_table regclass := to_regclass('$$sqlTableName');
            legacy_exists boolean;
            fk record;
            statement text;
            updates text[] := ARRAY[]::text[];
            constraints text[] := ARRAY[]::text[];
        BEGIN
            IF target_table IS NULL THEN
                RETURN;
            END IF;

            EXECUTE format('SELECT EXISTS (SELECT 1 FROM %s WHERE length(%I) = %s)',
                target_table, '$$sqlIdColumn', $$size) INTO legacy_exists;
            IF NOT legacy_exists THEN
                RETURN;
            END IF;

            -- Drop every affected foreign key before changing any column or value.
            FOR fk IN
                SELECT c.*, c.conrelid::regclass AS child_table,
                       pg_get_constraintdef(c.oid) AS definition
                FROM pg_constraint c
                JOIN pg_attribute a ON a.attrelid = c.confrelid AND a.attnum = ANY(c.confkey)
                WHERE c.contype = 'f' AND c.confrelid = target_table AND a.attname = '$$sqlIdColumn'
            LOOP
                constraints := array_append(constraints, format('ALTER TABLE %s ADD CONSTRAINT %I %s',
                    fk.child_table, fk.conname, fk.definition));
                EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.child_table, fk.conname);

                updates := updates || ARRAY(
                    SELECT format('$$remapColumn', fk.child_table, a.attname, '$$sqlPrefix')
                    FROM unnest(fk.conkey, fk.confkey) AS key(child, parent)
                    JOIN pg_attribute a ON a.attrelid = fk.conrelid AND a.attnum = key.child
                    JOIN pg_attribute p ON p.attrelid = target_table AND p.attnum = key.parent
                    WHERE p.attname = '$$sqlIdColumn'
                );
            END LOOP;

            EXECUTE format('$$remapColumn', target_table, '$$sqlIdColumn', '$$sqlPrefix');

            FOREACH statement IN ARRAY updates LOOP
                EXECUTE statement;
            END LOOP;
            FOREACH statement IN ARRAY constraints LOOP
                EXECUTE statement;
            END LOOP;
        END;
        $remap$;
    """.trimIndent()
}

/** PostgreSQL format template taking a table, column and prefix as arguments. */
private fun nanoIdColumnRemapSql(size: Int, varcharLength: Int) = $$"""
    ALTER TABLE %1$s ALTER COLUMN %2$I TYPE varchar($$varcharLength);
    UPDATE %1$s SET %2$I = %3$L || %2$I WHERE length(%2$I) = $$size;
""".trimIndent()

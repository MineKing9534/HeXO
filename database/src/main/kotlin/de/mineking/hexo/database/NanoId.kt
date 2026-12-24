package de.mineking.hexo.database

import org.jetbrains.exposed.v1.core.dao.id.IdTable
import org.jetbrains.exposed.v1.core.like
import io.viascom.nanoid.NanoId as NanoIdGenerator

@JvmInline
value class NanoId(val value: String) {
    companion object {
        fun generate(
            prefix: String,
            config: NanoIdConfig = NanoIdConfig.Long,
        ) = NanoId(prefix + NanoIdGenerator.generate(config.size, config.alphabet))
    }
}

/** Configures the random portion of a NanoId; the prefix is added separately. */
data class NanoIdConfig(
    val size: Int,
    val alphabet: String,
) {
    companion object {
        private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

        val Short = NanoIdConfig(size = 6, alphabet = ALPHABET)
        val Medium = NanoIdConfig(size = 8, alphabet = ALPHABET)
        val Long = NanoIdConfig(size = 16, alphabet = ALPHABET)
    }
}

abstract class NanoIdTable<T : Any>(
    name: String,
    idColumnName: String = "id",
    private val prefix: String,
    private val config: NanoIdConfig = NanoIdConfig.Long,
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

/** Re-generates existing prefixed NanoIds with a new random length and updates all foreign keys. */
suspend fun Transaction.remapNanoIdLength(
    table: NanoIdTable<*>,
    prefix: String,
    oldLength: Int,
    newConfig: NanoIdConfig,
) {
    require(prefix.isNotEmpty()) { "NanoId prefix must not be empty" }
    require(oldLength > prefix.length) { "Old NanoId length must include a random portion" }
    require(newConfig.size > 0) { "New NanoId random length must be positive" }
    require(newConfig.alphabet.length in 1..256) { "New NanoId alphabet must contain 1 to 256 characters" }

    exec(table.nanoIdLengthRemapSql(prefix, oldLength, newConfig))
}

private fun String.quoteQualifiedIdentifier() = split('.').joinToString(".") { "\"${it.replace("\"", "\"\"")}\"" }

private fun String.escapeSqlLiteral() = replace("'", "''")

private val dropAndRememberForeignKeySql =
    // language=SQL
    """
    constraints := array_append(constraints, format('ALTER TABLE %s ADD CONSTRAINT %I %s',
        fk.child_table, fk.conname, fk.definition));
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.child_table, fk.conname);
    """.trimIndent()

private val recreateForeignKeysSql =
    // language=SQL
    """
    FOREACH statement IN ARRAY constraints LOOP
        EXECUTE statement;
    END LOOP;
    """.trimIndent()

private fun NanoIdTable<*>.nanoIdLengthRemapSql(prefix: String, oldLength: Int, newConfig: NanoIdConfig): String {
    val sqlTableName = tableName.quoteQualifiedIdentifier().escapeSqlLiteral()
    val sqlIdColumn = id.name.escapeSqlLiteral()
    val sqlPrefix = prefix.escapeSqlLiteral()
    val sqlAlphabet = newConfig.alphabet.escapeSqlLiteral()
    val newLength = prefix.length + newConfig.size
    val guardSql = nanoIdLengthRemapGuardSql(sqlTableName, sqlIdColumn, sqlPrefix, prefix.length, oldLength)
    val mappingSql = nanoIdLengthRemapMappingSql(
        sqlTableName, sqlIdColumn, sqlPrefix, sqlAlphabet, prefix.length, oldLength, newConfig.size,
        newConfig.alphabet.length,
    )
    val dependentConstraintsSql = nanoIdLengthRemapDependentConstraintsSql(sqlIdColumn)
    val foreignKeyRemapSql = nanoIdLengthRemapForeignKeysSql(sqlIdColumn, newLength)
    val applyRemapSql = nanoIdLengthRemapApplySql(sqlIdColumn, newLength)

    // language=SQL
    return $$"""
        DO $remap$
        DECLARE
            target_table regclass := to_regclass('$$sqlTableName');
            fk record;
            statement text;
            child_id_column text;
            parent_id_column text;
            join_condition text;
            updates text[] := ARRAY[]::text[];
            alterations text[] := ARRAY[]::text[];
            constraints text[] := ARRAY[]::text[];
        BEGIN
            $$guardSql
            $$mappingSql

            $$dependentConstraintsSql

            $$foreignKeyRemapSql

            $$applyRemapSql
        END;
        $remap$;
    """.trimIndent()
}

private fun nanoIdLengthRemapGuardSql(
    sqlTableName: String,
    sqlIdColumn: String,
    sqlPrefix: String,
    prefixLength: Int,
    oldLength: Int,
): String =
    // language=SQL
    $$"""
    IF target_table IS NULL THEN
        RETURN;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM $$sqlTableName
        WHERE length("$$sqlIdColumn") = $$oldLength
          AND left("$$sqlIdColumn", $$prefixLength) = '$$sqlPrefix'
    ) THEN
        RETURN;
    END IF;
    """.trimIndent()

private fun nanoIdLengthRemapMappingSql(
    sqlTableName: String,
    sqlIdColumn: String,
    sqlPrefix: String,
    sqlAlphabet: String,
    prefixLength: Int,
    oldLength: Int,
    size: Int,
    alphabetLength: Int,
): String =
    // language=SQL
    $$"""
    CREATE TEMP TABLE nano_id_remap (
        old_id text PRIMARY KEY,
        new_id text NOT NULL UNIQUE
    ) ON COMMIT DROP;

    INSERT INTO nano_id_remap (old_id, new_id)
    SELECT "$$sqlIdColumn",
           '$$sqlPrefix' || (
               SELECT string_agg(
                   substring('$$sqlAlphabet' FROM
                       (COALESCE(
                           sample.byte_value,
                           get_byte(decode(md5(gen_random_uuid()::text || "$$sqlIdColumn" ||
                               characters.position::text || 'fallback'), 'hex'), 0)
                       ) % $$alphabetLength) + 1 FOR 1),
                   '' ORDER BY characters.position
               )
               FROM generate_series(0, $${size - 1}) AS characters(position)
               LEFT JOIN LATERAL (
                   SELECT candidate.byte_value
                   FROM generate_series(1, 100) AS attempts(number)
                   CROSS JOIN LATERAL (
                       SELECT get_byte(
                           decode(
                               md5(gen_random_uuid()::text || "$$sqlIdColumn" ||
                                   characters.position::text || attempts.number::text),
                               'hex'),
                           0
                       ) AS byte_value
                   ) AS candidate
                   WHERE candidate.byte_value <
                       $${(256 / alphabetLength) * alphabetLength}
                   LIMIT 1
               ) AS sample ON TRUE
           )
    FROM $$sqlTableName
    WHERE length("$$sqlIdColumn") = $$oldLength
      AND left("$$sqlIdColumn", $$prefixLength) = '$$sqlPrefix';
    """.trimIndent()

private fun nanoIdLengthRemapDependentConstraintsSql(sqlIdColumn: String): String =
    // language=SQL
    $$"""
    -- Drop constraints that reference direct child tables too, because their FK key columns may change.
    FOR fk IN
        SELECT c.*, c.conrelid::regclass AS child_table,
               pg_get_constraintdef(c.oid) AS definition
        FROM pg_constraint c
        WHERE c.contype = 'f'
          AND c.confrelid IN (
              SELECT direct.conrelid
              FROM pg_constraint direct
              JOIN pg_attribute a ON a.attrelid = direct.confrelid AND a.attnum = ANY(direct.confkey)
              WHERE direct.contype = 'f' AND direct.confrelid = target_table AND a.attname = '$$sqlIdColumn'
          )
    LOOP
        $$dropAndRememberForeignKeySql
    END LOOP;
    """.trimIndent()

private fun nanoIdLengthRemapForeignKeysSql(sqlIdColumn: String, newLength: Int): String =
    // language=SQL
    $$"""
    FOR fk IN
        SELECT c.*, c.conrelid::regclass AS child_table,
               pg_get_constraintdef(c.oid) AS definition
        FROM pg_constraint c
        JOIN pg_attribute a ON a.attrelid = c.confrelid AND a.attnum = ANY(c.confkey)
        WHERE c.contype = 'f' AND c.confrelid = target_table AND a.attname = '$$sqlIdColumn'
    LOOP
        $$dropAndRememberForeignKeySql

        SELECT
            max(a.attname) FILTER (WHERE p.attname = '$$sqlIdColumn'),
            max(p.attname) FILTER (WHERE p.attname = '$$sqlIdColumn'),
            string_agg(format('child.%I = parent.%I', a.attname, p.attname), ' AND ' ORDER BY key.position)
        INTO child_id_column, parent_id_column, join_condition
        FROM unnest(fk.conkey, fk.confkey) WITH ORDINALITY AS key(child, parent, position)
        JOIN pg_attribute a ON a.attrelid = fk.conrelid AND a.attnum = key.child
        JOIN pg_attribute p ON p.attrelid = target_table AND p.attnum = key.parent;

        updates := array_append(updates, format(
            'UPDATE %s AS child SET %I = remap.new_id FROM pg_temp.nano_id_remap AS remap ' ||
            'JOIN %s AS parent ON parent.%I = remap.old_id WHERE %s',
            fk.child_table, child_id_column, target_table, parent_id_column, join_condition));

        alterations := alterations || ARRAY(
            SELECT format('ALTER TABLE %s ALTER COLUMN %I TYPE varchar(%s)',
                fk.child_table, a.attname, GREATEST($$newLength, a.atttypmod - 4))
            FROM unnest(fk.conkey, fk.confkey) AS key(child, parent)
            JOIN pg_attribute a ON a.attrelid = fk.conrelid AND a.attnum = key.child
            JOIN pg_attribute p ON p.attrelid = target_table AND p.attnum = key.parent
            WHERE p.attname = '$$sqlIdColumn'
              AND a.atttypid = 'character varying'::regtype AND a.atttypmod >= 4
              AND a.atttypmod - 4 < $$newLength
        );
    END LOOP;
    """.trimIndent()

private fun nanoIdLengthRemapApplySql(sqlIdColumn: String, newLength: Int): String =
    // language=SQL
    $$"""
    alterations := array_append(alterations,
        format('ALTER TABLE %s ALTER COLUMN %I TYPE varchar(%s)', target_table, '$$sqlIdColumn', $$newLength));
    FOREACH statement IN ARRAY alterations LOOP
        EXECUTE statement;
    END LOOP;

    FOREACH statement IN ARRAY updates LOOP
        EXECUTE statement;
    END LOOP;
    EXECUTE format(
        'UPDATE %s AS parent SET %I = remap.new_id FROM pg_temp.nano_id_remap AS remap ' ||
        'WHERE parent.%I = remap.old_id',
        target_table, '$$sqlIdColumn', '$$sqlIdColumn');
    $$recreateForeignKeysSql

    DROP TABLE pg_temp.nano_id_remap;
    """.trimIndent()

private fun NanoIdTable<*>.nanoIdPrefixRemapSql(prefix: String, size: Int): String {
    val sqlTableName = tableName.quoteQualifiedIdentifier().escapeSqlLiteral()
    val sqlIdColumn = id.name.escapeSqlLiteral()
    val sqlPrefix = prefix.escapeSqlLiteral()
    val remapColumn = nanoIdColumnRemapSql(size, prefix.length + size)

    // language=SQL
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
                $$dropAndRememberForeignKeySql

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
            $$recreateForeignKeysSql
        END;
        $remap$;
    """.trimIndent()
}

/** PostgreSQL format template taking a table, column and prefix as arguments. */
private fun nanoIdColumnRemapSql(size: Int, varcharLength: Int) =
    // language=SQL
    $$"""
    ALTER TABLE %1$s ALTER COLUMN %2$I TYPE varchar($$varcharLength);
    UPDATE %1$s SET %2$I = %3$L || %2$I WHERE length(%2$I) = $$size;
    """.trimIndent()

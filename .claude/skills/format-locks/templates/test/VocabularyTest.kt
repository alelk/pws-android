package io.github.myorg.myapp.infra

import io.github.myorg.myapp.domain.item.ItemStatus
import io.github.myorg.myapp.domain.item.Priority
import io.github.myorg.myapp.domain.identity.MemberRole
import io.github.myorg.myapp.domain.audit.AuditKind
import io.github.myorg.myapp.domain.item.ItemOrigin
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import java.sql.DriverManager
import kotlin.reflect.KClass

/*
 * TEMPLATE (evidence: family-planner step 76 S8, VocabularyTest: 44 keys at the first run, all matched; 50 at step 81).
 * Every list of allowed values in the schema - `CHECK (c = ANY (ARRAY[...]))`, `c <@ ARRAY[...]`, a one-value
 * CHECK, a dictionary DOMAIN - is the Kotlin vocabulary it mirrors, value for value. A value added to an enum and
 * forgotten in the schema fails HERE, not on the first write of a live tenant.
 */

/** The stored names of an enum: what the repositories write with `.name`. */
private inline fun <reified E : Enum<E>> names(): Set<String> = enumValues<E>().map { it.name }.toSet()

/** The stored names of a sealed type whose discriminator column holds the variant's simple name. */
private fun variants(type: KClass<*>): Set<String> = type.sealedSubclasses.map { it.simpleName!! }.toSet()

/**
 * Key = `table.column`, or `domain:<name>` for a dictionary domain. One key may name SEVERAL Kotlin types (a domain
 * shared by two of them: the schema's list must equal EACH). A column whose values appear in several constraints is
 * compared as the union.
 */
private val VOCABULARY: Map<String, List<Set<String>>> =
    mapOf(
        "item.status" to listOf(names<ItemStatus>()),
        "item.priority" to listOf(names<Priority>()),
        "domain:member_role" to listOf(names<MemberRole>()),
        "item.origin_kind" to listOf(variants(ItemOrigin::class)),
        // The stored code of a kind is not its constant's name: compare the property that is written.
        "domain:audit_kind" to listOf(AuditKind.entries.map { it.code }.toSet()),
    )

/**
 * Text columns whose NAME says "classifier" and whose values are deliberately not a closed list - each with the reason.
 * Ratchet: compared by exact equality; a new entry is a decision, a vanished one fails too.
 */
private val KNOWN_FREE_TEXT_KINDS: Map<String, String> =
    mapOf(
        "attachment.content_type" to "a MIME type, checked by the domain against the upload allow-list before the bytes are read",
        "job.failure_reason" to "free text of a failure, for a person reading the row",
        "audit.reason" to "the wire's reason as the answer named it; it grows with every reason - a list here would be a second copy",
    )

private val CLASSIFIER_NAME =
    Regex(
        "(^|_)(kind|type|status|state|category|reason|source|mode|period|audience|role|channel|" +
            "boundary|severity|speaker|mark|outcome)$",
    )

class VocabularyTest :
    BaseRepositoryTest({
        test("every list of allowed values in the schema is the Kotlin vocabulary it mirrors") {
            val found = schemaVocabularies()
            withClue("columns with a list in the schema and no entry in VOCABULARY, or the reverse") {
                found.keys shouldBe VOCABULARY.keys
            }
            VOCABULARY.forEach { (column, kotlin) ->
                kotlin.forEach { values -> withClue(column) { found.getValue(column) shouldBe values } }
            }
        }

        test("every classifier text column has a list, a dictionary domain, or a reason in KNOWN_FREE_TEXT_KINDS") {
            val listed = schemaVocabularies().keys
            val unlisted =
                classifierColumns()
                    .filterNot { (column, domain) -> column in listed || (domain != null && "domain:$domain" in listed) }
                    .map { it.first }
                    .toSet()
            unlisted shouldBe KNOWN_FREE_TEXT_KINDS.keys
        }
    })

private fun admin() = DriverManager.getConnection(BaseRepositoryTest.containerJdbcUrl(), "admin", "admin")

// The shapes pg_get_constraintdef prints. Fragile on purpose: a new shape (a second list syntax) must fail the
// FIRST test (a column "found" only in the schema or not at all), not be silently ignored - extend the regexes then.
private val ANY_LIST = Regex("""\(?(\w+)\)?(?:::text)? = ANY \(ARRAY\[([^\]]*)]\)""")
private val CONTAINED_LIST = Regex("""\(?(\w+)\)? <@ ARRAY\[([^\]]*)]""")
private val ONE_VALUE = Regex("""^CHECK \(\((\w+) = '([^']*)'::text\)\)$""")
private val QUOTED = Regex("""'([^']*)'::text""")

/** `table.column` (or `domain:<name>`, with `VALUE` as the column) -> every value its constraints allow. */
private fun schemaVocabularies(): Map<String, Set<String>> {
    val rows =
        admin().use { conn ->
            conn.createStatement().use { st ->
                st
                    .executeQuery(
                        """
                        SELECT coalesce(rel.relname, 'domain:' || typ.typname), rel.relname IS NULL, pg_get_constraintdef(con.oid)
                        FROM pg_constraint con
                        LEFT JOIN pg_class rel ON rel.oid = con.conrelid
                        LEFT JOIN pg_type typ ON typ.oid = con.contypid
                        LEFT JOIN pg_namespace ns ON ns.oid = coalesce(rel.relnamespace, typ.typnamespace)
                        WHERE con.contype = 'c' AND ns.nspname = 'public'
                        """.trimIndent(),
                    ).use { rs -> buildList { while (rs.next()) add(Triple(rs.getString(1), rs.getBoolean(2), rs.getString(3))) } }
            }
        }
    val found = mutableMapOf<String, MutableSet<String>>()
    rows.forEach { (owner, isDomain, def) ->
        fun add(column: String, values: Collection<String>) {
            val key = if (isDomain) owner else "$owner.$column"
            found.getOrPut(key) { mutableSetOf() } += values
        }
        (ANY_LIST.findAll(def) + CONTAINED_LIST.findAll(def)).forEach { m ->
            add(m.groupValues[1], QUOTED.findAll(m.groupValues[2]).map { it.groupValues[1] }.toList())
        }
        ONE_VALUE.find(def)?.let { m -> add(m.groupValues[1], listOf(m.groupValues[2])) }
    }
    return found
}

/** Text (or text-array) columns named like a classifier, with their domain if they have one. */
private fun classifierColumns(): List<Pair<String, String?>> =
    admin()
        .use { conn ->
            conn.createStatement().use { st ->
                st
                    .executeQuery(
                        """
                        SELECT rel.relname || '.' || a.attname, CASE WHEN typ.typtype = 'd' THEN typ.typname END
                        FROM pg_attribute a
                        JOIN pg_class rel ON rel.oid = a.attrelid AND rel.relkind = 'r'
                        JOIN pg_namespace ns ON ns.oid = rel.relnamespace AND ns.nspname = 'public'
                        JOIN pg_type typ ON typ.oid = a.atttypid
                        WHERE a.attnum > 0 AND NOT a.attisdropped AND rel.relname <> 'flyway_schema_history'
                          AND (a.atttypid IN ('text'::regtype, 'text[]'::regtype) OR typ.typbasetype = 'text'::regtype)
                        """.trimIndent(),
                    ).use { rs -> buildList { while (rs.next()) add(rs.getString(1) to rs.getString(2)) } }
            }
        }.filter { (column, _) -> CLASSIFIER_NAME.containsMatchIn(column.substringAfter('.')) }

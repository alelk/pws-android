package io.github.myorg.myapp.infra

import io.github.myorg.myapp.infra.item.AssignmentPm
import io.github.myorg.myapp.infra.item.ItemSpecPm
import io.github.myorg.myapp.infra.item.PmJson
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.sql.DriverManager

/*
 * TEMPLATE (evidence: family-planner step 76 S5, StoredFormatTest, 67 samples over 28 jsonb columns).
 * Lives in server:infra next to BaseRepositoryTest (a Testcontainers Postgres with migrations applied).
 *
 * The samples are written BY HAND and only ever ADDED. There is deliberately no "if the file is missing, write it":
 * a test that writes its own sample is green by construction.
 */

/** Every JSONB column and the serializer that writes it. Keys are `table.column`. */
private val STORED_FORMATS: Map<String, KSerializer<*>> =
    mapOf(
        "item.spec" to ItemSpecPm.serializer(),
        "item_series.assignment" to AssignmentPm.serializer(),
        "item_series.template" to ItemSpecPm.serializer(), // one model, several columns: one sample each
        "digest.sources" to ListSerializer(String.serializer()), // a plain list: one sample without a suffix
    )

/**
 * Keys SQL reads out of the JSON (generated column, index, CHECK, `->>`): every sample of the column - or of the one
 * variant, when the key belongs to a variant (`column.variant`) - carries them. Renaming one breaks the schema, not
 * only a decoder.
 */
private val SQL_READ_KEYS: Map<String, Set<String>> =
    mapOf(
        "item.spec" to setOf("title", "weight", "estimateMs"),
        "item_series.assignment" to setOf("type"),
    )

private val GOLDEN_DIR: File =
    File(requireNotNull(StoredFormatTest::class.java.getResource("/pm-golden")) { "pm-golden is missing" }.toURI())

/**
 * `table.column[.variant[.label]].json` -> (column, variant or ""). A LABEL is a second sample of one variant - the
 * shape it took after an extension (`item_series.assignment.each.priceBySeat.json`), the old sample staying as it was;
 * it is not a variant of its own. Consequence: a column WITHOUT variants cannot have a labelled sample in this scheme.
 */
private fun File.columnAndVariant(): Pair<String, String> {
    val parts = name.removeSuffix(".json").split('.')
    return "${parts[0]}.${parts[1]}" to parts.getOrElse(2) { "" }
}

private fun goldenFiles(): List<File> =
    GOLDEN_DIR.listFiles().orEmpty().filter { it.name.endsWith(".json") }.sortedBy { it.name }

/** The variants a sample must exist for: a sealed model's serial names, or the one plain shape (""). */
@OptIn(ExperimentalSerializationApi::class)
private fun variantsOf(descriptor: SerialDescriptor): Set<String> =
    when {
        descriptor.kind == StructureKind.LIST -> variantsOf(descriptor.getElementDescriptor(0))
        descriptor.kind is PolymorphicKind.SEALED -> descriptor.getElementDescriptor(1).elementNames.toSet()
        else -> setOf("")
    }

/** The object itself, or each object of an array of objects. */
private fun JsonElement.objects(): List<JsonObject> =
    when (this) {
        is JsonObject -> listOf(this)
        is JsonArray -> filterIsInstance<JsonObject>()
        else -> emptyList()
    }

class StoredFormatTest :
    BaseRepositoryTest({
        test("the registry names exactly the jsonb columns of the schema") {
            val catalog =
                DriverManager.getConnection(containerJdbcUrl(), "admin", "admin").use { conn ->
                    conn.createStatement().use { st ->
                        st
                            .executeQuery(
                                "SELECT table_name || '.' || column_name FROM information_schema.columns " +
                                    "WHERE table_schema = 'public' AND data_type = 'jsonb'",
                            ).use { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }
                    }
                }
            catalog shouldBe STORED_FORMATS.keys
        }

        test("every column has a sample for every variant of its model, and no sample is a stranger") {
            val samples = goldenFiles().map { it.columnAndVariant() }.groupBy({ it.first }, { it.second })
            (samples.keys - STORED_FORMATS.keys).shouldBeEmpty()
            STORED_FORMATS.forEach { (column, serializer) ->
                withClue(column) { samples[column].orEmpty().toSet() shouldBe variantsOf(serializer.descriptor) }
            }
        }

        test("every sample reads and writes back to the same tree") {
            (goldenFiles().size > 2) shouldBe true // floor guard
            goldenFiles().forEach { file ->
                @Suppress("UNCHECKED_CAST")
                val serializer = STORED_FORMATS.getValue(file.columnAndVariant().first) as KSerializer<Any>
                val tree = PmJson.parseToJsonElement(file.readText())
                withClue(file.name) {
                    PmJson.encodeToJsonElement(serializer, PmJson.decodeFromJsonElement(serializer, tree)) shouldBe tree
                }
            }
        }

        test("the keys SQL reads are in every sample that must carry them") {
            SQL_READ_KEYS.forEach { (prefix, keys) ->
                val files = goldenFiles().filter { "${it.name.removeSuffix(".json")}.".startsWith("$prefix.") }
                withClue(prefix) { files.isNotEmpty() shouldBe true }
                files.forEach { file ->
                    PmJson.parseToJsonElement(file.readText()).objects().forEach { obj ->
                        withClue(file.name) { (keys - obj.keys).shouldBeEmpty() }
                    }
                }
            }
        }
    })

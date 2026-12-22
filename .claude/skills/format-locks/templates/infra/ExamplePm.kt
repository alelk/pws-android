package io.github.myorg.myapp.infra.item

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * TEMPLATE - what the golden samples in templates/resources/pm-golden/ pin. Distilled from the evidence project.
 *
 * ONE Json instance for every JSONB column: the lock re-encodes with the same instance the repositories use,
 * otherwise it tests a shape nobody writes.
 */
internal val PmJson: Json =
    Json {
        encodeDefaults = true // `v` and every defaulted field are written: a sample must carry them
        ignoreUnknownKeys = true // tolerant read; the TREE comparison in the lock still catches a dropped key
    }

/** `item.spec` - a plain (non-sealed) model: ONE sample, `item.spec.json`. Reusable "blank" shared by several tables. */
@Serializable
internal data class ItemSpecPm(
    val title: String, // read by SQL: generated column `item.title`  -> SQL_READ_KEYS
    val weight: Int, // read by SQL: generated column `item.weight`
    val estimateMs: Long?, // read by SQL
    val labels: List<String>,
    val v: Int = 1,
    // No defaults on the stored side before the first real row: a missing key is a red sample, not a silent fill.
)

/** `item_series.assignment` - a sealed model: one sample PER VARIANT, named by the @SerialName. */
@Serializable
internal sealed interface AssignmentPm {
    @Serializable
    @SerialName("single")
    data class Single(
        val memberId: String,
    ) : AssignmentPm

    /**
     * An extension added after rows existed: absent on read = "no per-seat price" (default), and an empty map is
     * NOT written, so `item_series.assignment.each.json` (written before the extension) re-encodes to the same
     * tree. The extension gets its own labelled sample: `item_series.assignment.each.priceBySeat.json`.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("each")
    data class Each(
        val members: List<String>,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val priceBySeat: Map<String, Int> = emptyMap(),
    ) : AssignmentPm
}

package japreader.core.lookup

import japreader.core.dict.TermStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Reads the data part of a Yomitan "freq" term-meta entry. Forms allowed by the schema:
 * 123, "123", {"value": 123, "displayValue": "123㋕"}, or any of those wrapped as
 * {"reading": "...", "frequency": ...}.
 */
object FrequencyData {
    /**
     * Frequency ranks from "freq" metadata, keyed by (expression, reading); reading ""
     * when the dictionary gives none. Lower is more common. [written]: leave out how common
     * the word is in kana (JPDB marks those ranks ㋕), which says nothing about its kanji.
     */
    fun ranks(store: TermStore, expressions: Collection<String>, written: Boolean = false): Map<Pair<String, String>, Int> {
        val out = mutableMapOf<Pair<String, String>, Int>()
        for (meta in store.findTermMeta(expressions)) {
            if (meta.row.mode != "freq" || written && '㋕' in meta.row.dataJson) continue
            val (reading, value) = parse(meta.row.dataJson) ?: continue
            val key = meta.row.expression to (reading ?: "")
            out[key] = minOf(out[key] ?: Int.MAX_VALUE, value)
        }
        return out
    }

    /** Returns (reading or null, numeric value), or null if there is no number. */
    fun parse(dataJson: String): Pair<String?, Int>? = parse(Json.parseToJsonElement(dataJson))

    private fun parse(e: JsonElement): Pair<String?, Int>? = when (e) {
        is JsonPrimitive -> number(e)?.let { null to it }
        is JsonObject -> when {
            "frequency" in e -> parse(e.getValue("frequency"))?.let { (_, v) ->
                (e["reading"] as? JsonPrimitive)?.content to v
            }
            "value" in e -> (e["value"] as? JsonPrimitive)?.let(::number)?.let { null to it }
            else -> null
        }
        else -> null
    }

    private fun number(p: JsonPrimitive): Int? =
        p.doubleOrNull?.toInt() ?: Regex("""\d+""").find(p.content)?.value?.toIntOrNull()
}

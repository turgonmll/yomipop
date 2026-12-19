package japreader.core.lookup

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

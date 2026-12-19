// Port of Yomitan's ext/js/language/language-transformer.js (GPL-3.0,
// https://github.com/yomidevs/yomitan). The rules themselves are exported from
// Yomitan's japanese-transforms.js by tools/export-transforms.mjs.
package japreader.core.deinflect

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Turns conjugated text back into candidate dictionary forms
 * (食べさせられた → 食べさせられる, 食べさせる, 食べる, ...).
 *
 * Each candidate carries condition flags (which word types it can be, such as
 * "Ichidan verb") so the lookup can reject dictionary entries of the wrong type,
 * and the chain of transforms applied, for display ("causative · passive · past").
 */
class Deinflector private constructor(
    private val transforms: List<Transform>,
    private val partOfSpeechFlags: Map<String, Long>,
) {
    enum class RuleType { SUFFIX, PREFIX, WHOLE_WORD }

    class Rule(
        val type: RuleType,
        val inflected: String,
        val deinflected: String,
        val conditionsIn: Long,
        val conditionsOut: Long,
    ) {
        fun matches(text: String): Boolean = when (type) {
            RuleType.SUFFIX -> text.endsWith(inflected)
            RuleType.PREFIX -> text.startsWith(inflected)
            RuleType.WHOLE_WORD -> text == inflected
        }

        fun apply(text: String): String = when (type) {
            RuleType.SUFFIX -> text.substring(0, text.length - inflected.length) + deinflected
            RuleType.PREFIX -> deinflected + text.substring(inflected.length)
            RuleType.WHOLE_WORD -> deinflected
        }
    }

    class Transform(val id: String, val name: String, val description: String?, val rules: List<Rule>)

    /** One candidate. [transforms] lists the transform names in reading order, e.g. [causative, passive, past]. */
    data class Candidate(val text: String, val conditions: Long, val transforms: List<String>)

    private class Frame(val transform: Transform, val ruleIndex: Int, val text: String)

    private class Work(val text: String, val conditions: Long, val trace: List<Frame>)

    /** All candidates for [source], starting with [source] itself (no transforms, conditions 0 = any). */
    fun deinflect(source: String): List<Candidate> {
        val results = mutableListOf(Work(source, 0, emptyList()))
        var i = 0
        while (i < results.size) {
            val (text, conditions, trace) = results[i].let { Triple(it.text, it.conditions, it.trace) }
            for (transform in transforms) {
                for ((j, rule) in transform.rules.withIndex()) {
                    if (!conditionsMatch(conditions, rule.conditionsIn)) continue
                    if (!rule.matches(text)) continue
                    val isCycle = trace.any { it.transform === transform && it.ruleIndex == j && it.text == text }
                    if (isCycle) continue
                    // Newest frame first, as in Yomitan, which gives reading order.
                    results.add(Work(rule.apply(text), rule.conditionsOut, listOf(Frame(transform, j, text)) + trace))
                }
            }
            i++
        }
        return results.map { w -> Candidate(w.text, w.conditions, w.trace.map { it.transform.name }) }
    }

    /** Condition flags for a dictionary entry's word-class list (its "rules" field, e.g. ["v1", "vt"]). */
    fun flagsForPartsOfSpeech(partsOfSpeech: List<String>): Long =
        partsOfSpeech.fold(0L) { acc, pos -> acc or (partOfSpeechFlags[pos] ?: 0L) }

    companion object {
        /** Yomitan's rule: 0 means "any"; otherwise at least one shared flag. */
        fun conditionsMatch(current: Long, next: Long): Boolean = current == 0L || (current and next) != 0L

        /** Load rules in the JSON format written by tools/export-transforms.mjs. */
        fun fromJson(json: String): Deinflector {
            val root = Json.parseToJsonElement(json).jsonObject
            val conditions = root.getValue("conditions").jsonObject
            val flags = conditionFlags(conditions)

            fun flagsOf(names: List<String>, where: String): Long = names.fold(0L) { acc, n ->
                acc or (flags[n] ?: error("Unknown condition '$n' in $where"))
            }

            val transforms = root.getValue("transforms").jsonArray.map { t ->
                val obj = t.jsonObject
                val id = obj.str("id")
                Transform(
                    id = id,
                    name = obj.str("name"),
                    description = obj["description"]?.jsonPrimitive?.content,
                    rules = obj.getValue("rules").jsonArray.map { r ->
                        val rule = r.jsonObject
                        Rule(
                            type = when (val type = rule.str("type")) {
                                "suffix" -> RuleType.SUFFIX
                                "prefix" -> RuleType.PREFIX
                                "wholeWord" -> RuleType.WHOLE_WORD
                                else -> error("Unknown rule type '$type' in $id")
                            },
                            inflected = rule.str("inflected"),
                            deinflected = rule.str("deinflected"),
                            conditionsIn = flagsOf(rule.strList("conditionsIn"), id),
                            conditionsOut = flagsOf(rule.strList("conditionsOut"), id),
                        )
                    },
                )
            }

            val posFlags = conditions.filter { (_, c) -> c.jsonObject["isDictionaryForm"]?.jsonPrimitive?.boolean == true }
                .mapValues { (name, _) -> flags.getValue(name) }
            return Deinflector(transforms, posFlags)
        }

        /** Each leaf condition gets its own bit; a condition with sub-conditions is the OR of them. */
        private fun conditionFlags(conditions: JsonObject): Map<String, Long> {
            val flags = mutableMapOf<String, Long>()
            var nextBit = 0
            var pending = conditions.entries.toList()
            while (pending.isNotEmpty()) {
                val stillPending = pending.filter { (name, cond) ->
                    val subs = cond.jsonObject["subConditions"]?.jsonArray?.map { it.jsonPrimitive.content }
                    if (subs == null) {
                        require(nextBit < 63) { "Too many conditions" }
                        flags[name] = 1L shl nextBit++
                        false
                    } else if (subs.all { it in flags }) {
                        flags[name] = subs.fold(0L) { acc, s -> acc or flags.getValue(s) }
                        false
                    } else {
                        true
                    }
                }
                require(stillPending.size < pending.size) { "Cycle in sub-conditions" }
                pending = stillPending
            }
            return flags
        }

        private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content
        private fun JsonObject.strList(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }
    }
}

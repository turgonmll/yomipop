package japreader.core.dict

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Turns a term's glossary (plain strings or Yomitan "structured content", a
 * small HTML-like tree) into plain text pieces for display and Anki cards.
 */
object Glossary {
    /**
     * What a piece of text is, taken from the `data.content` label of the list it
     * sits in (JMdict for Yomitan uses glossary, notes, references, infoGlossary,
     * antonyms, sourceLanguages, formsTable, ...). Plain string glossaries are GLOSS.
     */
    data class Piece(val kind: String, val text: String)

    const val GLOSS = "glossary"

    data class Example(val japanese: String, val english: String)

    /** One numbered meaning, ready to show. */
    data class Sense(
        val tags: List<String>,
        val glosses: List<String>,
        val examples: List<Example> = emptyList(),
        val notes: List<String> = emptyList(),
    )

    /**
     * The senses in one glossary. Dictionaries that put several senses in one entry
     * and label them (Jitendex: sense-group / sense / glossary / example-sentence ...)
     * give one [Sense] each; others (JMdict for Yomitan: one row per sense) give one.
     */
    fun senses(glossaryJson: String): List<Sense> {
        val root = Json.parseToJsonElement(glossaryJson) as? JsonArray ?: return emptyList()
        if (hasLabel(root, "sense")) {
            val out = mutableListOf<Sense>()
            for (item in root) {
                if (item is JsonObject && item["type"]?.jsonPrimitive?.content == "structured-content") {
                    walkSenses(item["content"], emptyList(), out)
                }
            }
            return out
        }
        val pieces = pieces(glossaryJson)
        val glosses = pieces.filter { it.kind == GLOSS }.map { it.text }
        val notes = pieces.filter { it.kind != GLOSS && it.kind != "refGlosses" && it.kind != "attribution" }.map { it.text }
        return if (glosses.isEmpty() && notes.isEmpty()) emptyList() else listOf(Sense(emptyList(), glosses, notes = notes))
    }

    private val TAG_LABELS = setOf("part-of-speech-info", "misc-info", "field-info", "dialect-info")
    private val NOTE_LABELS = setOf("sense-note-content", "info-gloss-content", "lang-source-content")
    private val SKIP_LABELS = setOf("forms", "attribution", "graphic", "graphic-attribution")

    private fun label(node: JsonObject) = ((node["data"] as? JsonObject)?.get("content") as? JsonPrimitive)?.content

    private fun hasLabel(node: JsonElement?, wanted: String): Boolean = when (node) {
        is JsonArray -> node.any { hasLabel(it, wanted) }
        is JsonObject -> label(node) == wanted || hasLabel(node["content"], wanted)
        else -> false
    }

    private fun children(node: JsonElement?): List<JsonElement> = when (node) {
        null -> emptyList()
        is JsonArray -> node
        else -> listOf(node)
    }

    private fun walkSenses(node: JsonElement?, inherited: List<String>, out: MutableList<Sense>) {
        for (child in children(node)) {
            if (child !is JsonObject) continue
            when (label(child)) {
                in SKIP_LABELS -> Unit
                "sense-group" -> {
                    // Word-class tags written once for the senses that follow.
                    val content = children(child["content"])
                    val tags = content.filterIsInstance<JsonObject>().filter { label(it) in TAG_LABELS }.map { text(it["content"]) }
                    walkSenses(JsonArray(content.filter { it !is JsonObject || label(it) !in TAG_LABELS }), inherited + tags, out)
                }
                "sense" -> out += readSense(child, inherited)
                else -> walkSenses(child["content"], inherited, out)
            }
        }
    }

    private fun readSense(sense: JsonObject, inherited: List<String>): Sense {
        val tags = inherited.toMutableList()
        val glosses = mutableListOf<String>()
        val examples = mutableListOf<Example>()
        val notes = mutableListOf<String>()
        fun visit(node: JsonElement?) {
            for (child in children(node)) {
                if (child !is JsonObject) continue
                when (label(child)) {
                    in TAG_LABELS -> tags += text(child["content"])
                    "glossary" -> children(child["content"]).forEach { li -> text(li).takeIf { it.isNotBlank() }?.let { glosses += it } }
                    "example-sentence" -> {
                        val parts = children(child["content"]).filterIsInstance<JsonObject>()
                        val ja = parts.firstOrNull { label(it) == "example-sentence-a" }?.let { text(it["content"]) }.orEmpty()
                        val en = parts.firstOrNull { label(it) == "example-sentence-b" }?.let { text(it["content"]) }.orEmpty()
                        if (ja.isNotBlank()) examples += Example(ja.trim(), en.trim())
                    }
                    in NOTE_LABELS -> notes += text(child["content"]).trim()
                    "xref" -> notes += xref(child)
                    in SKIP_LABELS -> Unit
                    else -> visit(child["content"])
                }
            }
        }
        visit(sense["content"])
        return Sense(tags.filter { it.isNotBlank() }, glosses, examples, notes.filter { it.isNotBlank() })
    }

    /** "See also 一の字点: kana iteration mark". */
    private fun xref(node: JsonObject): String {
        val parts = mutableListOf<String>()
        var gloss = ""
        fun visit(n: JsonElement?) {
            for (c in children(n)) {
                if (c !is JsonObject) continue
                when (label(c)) {
                    "xref-content" -> parts += text(c["content"]).trim()
                    "xref-glossary", "redirect-glossary" -> if (gloss.isEmpty()) gloss = text(c["content"]).trim()
                    else -> visit(c["content"])
                }
            }
        }
        visit(node["content"])
        return parts.joinToString(" ") + if (gloss.isNotEmpty()) ": $gloss" else ""
    }

    fun pieces(glossaryJson: String): List<Piece> {
        val out = mutableListOf<Piece>()
        for (item in Json.parseToJsonElement(glossaryJson) as? JsonArray ?: return emptyList()) {
            when (item) {
                is JsonPrimitive -> out += Piece(GLOSS, item.content)
                is JsonObject -> when (item["type"]?.jsonPrimitive?.content) {
                    "text" -> item["text"]?.jsonPrimitive?.content?.let { out += Piece(GLOSS, it) }
                    "structured-content" -> collect(item["content"], GLOSS, out)
                    else -> Unit // images: not shown
                }
                else -> Unit // deinflection arrays (format 3 "[uninflected, [rules]]"): not glossary text
            }
        }
        return out.filter { it.text.isNotBlank() }
    }

    /** The plain glosses of one sense, e.g. "to go; to move (towards); to head (towards)". */
    fun glossText(glossaryJson: String): String =
        pieces(glossaryJson).filter { it.kind == GLOSS }.joinToString("; ") { it.text }

    /**
     * Walks the tree; every <li>, and every <div>/<td> with no list or block inside it,
     * becomes one piece of the enclosing kind.
     */
    private fun collect(node: JsonElement?, kind: String, out: MutableList<Piece>) {
        when (node) {
            null -> Unit
            is JsonPrimitive -> out += Piece(kind, node.content)
            is JsonArray -> node.forEach { collect(it, kind, out) }
            is JsonObject -> {
                val tag = (node["tag"] as? JsonPrimitive)?.content
                val myKind = label(node) ?: kind
                when (tag) {
                    "li" -> out += Piece(myKind, text(node["content"]))
                    "div", "td", "th" ->
                        if (hasBlock(node["content"])) collect(node["content"], myKind, out)
                        else out += Piece(myKind, text(node["content"]))
                    "table" -> if (myKind != "formsTable") collect(node["content"], myKind, out)
                    "img", "br" -> Unit
                    "ul", "ol", "tr", "thead", "tbody", "tfoot" -> collect(node["content"], myKind, out)
                    else -> out += Piece(myKind, text(node["content"]))
                }
            }
        }
    }

    private val BLOCK_TAGS = setOf("ul", "ol", "li", "div", "table")

    private fun hasBlock(node: JsonElement?): Boolean = when (node) {
        is JsonArray -> node.any { hasBlock(it) }
        is JsonObject -> (node["tag"] as? JsonPrimitive)?.content in BLOCK_TAGS || hasBlock(node["content"])
        else -> false
    }

    /** Flatten a subtree to text, leaving out furigana (<rt>) and parentheses for it (<rp>). */
    private fun text(node: JsonElement?): String = when (node) {
        null -> ""
        is JsonPrimitive -> node.content
        is JsonArray -> node.joinToString("") { text(it) }
        is JsonObject -> if (label(node) == "attribution-footnote") "" else when ((node["tag"] as? JsonPrimitive)?.content) {
            "rt", "rp", "img" -> ""
            "br" -> " "
            else -> text(node["content"]) + if (label(node) == "reference-label") " " else ""
        }
    }
}

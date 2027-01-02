// Data model for Yomitan-format dictionaries (format 3). Field meanings follow
// Yomitan's ext/data/schemas/dictionary-*-schema.json.
package japreader.core.dict

/** A dictionary's index.json, plus our own bookkeeping. */
data class DictionaryInfo(
    val id: Long = 0,
    val title: String,
    val revision: String,
    val format: Int,
    val author: String? = null,
    val attribution: String? = null,
    val description: String? = null,
    val url: String? = null,
    val sourceLanguage: String? = null,
    val targetLanguage: String? = null,
    val sequenced: Boolean = false,
    /** Lower comes first in lookup results. */
    val priority: Int = 0,
    val enabled: Boolean = true,
    val termCount: Int = 0,
) {
    /** JMnedict: names of people, places and companies, not words. */
    val isNames: Boolean get() = title.startsWith("JMnedict")
}

/** One row of a term bank: one (expression, reading) with its definitions. */
data class TermRow(
    val expression: String,
    val reading: String,
    /** Space-separated in the file; e.g. ["n", "uk"]. */
    val definitionTags: List<String>,
    /** Word classes used for deinflection matching; e.g. ["v1", "vt"]. */
    val rules: List<String>,
    val score: Int,
    /** The glossary array as raw JSON (strings and structured content), rendered later. */
    val glossaryJson: String,
    val sequence: Long,
    val termTags: List<String>,
)

/** A term row as stored, with its database id and dictionary. */
data class TermRecord(val id: Long, val dictionaryId: Long, val row: TermRow)

/** Only how a term is read, without its definitions. [priority]: its dictionary's place in the list. */
data class TermReading(val expression: String, val reading: String, val score: Int, val priority: Int, val rules: List<String> = emptyList())

/** Term metadata: frequency rank, pitch accent or IPA, as raw JSON. */
data class TermMetaRow(val expression: String, val mode: String, val dataJson: String)

data class TermMetaRecord(val dictionaryId: Long, val row: TermMetaRow)

/** A tag definition, e.g. "uk" = "word usually written using kana alone". */
data class TagRow(val name: String, val category: String, val order: Int, val notes: String, val score: Int)

/** One kanji from a kanji bank (KANJIDIC): readings, meanings and stats like strokes, grade, jlpt, freq. */
data class KanjiRow(
    val character: String,
    val onyomi: List<String>,
    val kunyomi: List<String>,
    val tags: List<String>,
    val meanings: List<String>,
    val stats: Map<String, String>,
)

data class KanjiRecord(val dictionaryId: Long, val row: KanjiRow)

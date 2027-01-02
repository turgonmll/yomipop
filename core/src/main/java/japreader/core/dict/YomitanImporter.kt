package japreader.core.dict

import japreader.core.text.JapaneseText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.zip.ZipFile

class DictionaryImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Reads a Yomitan dictionary .zip (format 3: index.json, term_bank_N.json,
 * term_meta_bank_N.json, tag_bank_N.json, kanji_bank_N.json) into a [DictionarySink].
 * Kanji meta banks (kanji frequencies) are skipped.
 */
class YomitanImporter(private val sink: DictionarySink) {

    /**
     * [onProgress] gets (files done, files total). Terms that [keepTerm] refuses are not
     * stored. Returns the new dictionary's id.
     */
    fun import(zipFile: File, keepTerm: (TermRow) -> Boolean = { true }, onProgress: (Int, Int) -> Unit = { _, _ -> }): Long {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries().toList().filter { !it.isDirectory }
            // index.json at the top, or in one folder when the zip wraps everything in one.
            val indexEntry = entries.filter { it.name.substringAfterLast('/') == "index.json" }.minByOrNull { it.name.count { c -> c == '/' } }
                ?: throw DictionaryImportException("Not a Yomitan dictionary: no index.json in ${zipFile.name}")
            val folder = indexEntry.name.substringBeforeLast('/', "")
            val index = parse(zip.read(indexEntry), "index.json").jsonObject
            val info = parseIndex(index)

            val banks = entries
                .filter { it.name.substringBeforeLast('/', "") == folder && BANK_FILE.matches(it.name.substringAfterLast('/')) }
                .sortedWith(compareBy({ bankKind(it.name) }, { bankNumber(it.name) }))

            val dictId = sink.beginDictionary(info)
            try {
                banks.forEachIndexed { i, entry ->
                    val name = entry.name.substringAfterLast('/')
                    // Entry by entry, saved in batches: a bank can be tens of MB (JPDB's
                    // frequency list is one 31 MB file), too big to hold as a whole on a
                    // phone with a 256 MB app memory limit.
                    zip.getInputStream(entry).use { input ->
                        forEachBatch(input, name) { batch ->
                            when (bankKind(name)) {
                                "term_bank" -> sink.addTerms(dictId, batch.map { parseTerm(it, name) }.filter(keepTerm))
                                "term_meta_bank" -> sink.addTermMeta(dictId, batch.map { parseTermMeta(it, name) })
                                "tag_bank" -> sink.addTags(dictId, batch.map { parseTag(it, name) })
                                "kanji_bank" -> sink.addKanji(dictId, batch.map { parseKanji(it, name) })
                                else -> Unit // kanji_meta_bank: not used
                            }
                        }
                    }
                    onProgress(i + 1, banks.size)
                }
                sink.commitDictionary(dictId)
            } catch (e: Exception) {
                // Clean up, but report the import's own error even if cleaning up fails too.
                runCatching { sink.abortDictionary(dictId) }.exceptionOrNull()?.let(e::addSuppressed)
                throw e as? DictionaryImportException ?: DictionaryImportException("Import failed: ${e.message}", e)
            }
            return dictId
        }
    }

    private fun parseIndex(o: JsonObject): DictionaryInfo {
        val format = (o["format"] ?: o["version"])?.jsonPrimitive?.intOrNull
        if (format != 3) throw DictionaryImportException("Unsupported dictionary format $format (only format 3 is supported)")
        return DictionaryInfo(
            title = o.string("title") ?: throw DictionaryImportException("index.json has no title"),
            revision = o.string("revision") ?: "",
            format = format,
            author = o.string("author"),
            attribution = o.string("attribution"),
            description = o.string("description"),
            url = o.string("url"),
            sourceLanguage = o.string("sourceLanguage"),
            targetLanguage = o.string("targetLanguage"),
            sequenced = o["sequenced"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }

    // [expression, reading, definitionTags, rules, score, glossary[], sequence, termTags]
    private fun parseTerm(e: JsonElement, file: String): TermRow {
        val a = e as? JsonArray ?: bad(file, e)
        if (a.size < 8) bad(file, e)
        return TermRow(
            expression = a[0].jsonPrimitive.content,
            reading = a[1].jsonPrimitive.content,
            definitionTags = tagList(a[2]),
            rules = tagList(a[3]),
            score = a[4].jsonPrimitive.intOrNull ?: 0,
            glossaryJson = a[5].jsonArray.toString(),
            sequence = a[6].jsonPrimitive.longOrNull ?: 0,
            termTags = tagList(a[7]),
        )
    }

    // [expression, "freq" | "pitch" | "ipa", data]
    private fun parseTermMeta(e: JsonElement, file: String): TermMetaRow {
        val a = e as? JsonArray ?: bad(file, e)
        if (a.size < 3) bad(file, e)
        return TermMetaRow(a[0].jsonPrimitive.content, a[1].jsonPrimitive.content, a[2].toString())
    }

    // [character, onyomi, kunyomi, tags, meanings[], stats{}]
    private fun parseKanji(e: JsonElement, file: String): KanjiRow {
        val a = e as? JsonArray ?: bad(file, e)
        if (a.size < 5) bad(file, e)
        return KanjiRow(
            character = a[0].jsonPrimitive.content,
            onyomi = tagList(a[1]),
            kunyomi = tagList(a[2]),
            tags = tagList(a[3]),
            meanings = a[4].jsonArray.map { it.jsonPrimitive.content },
            stats = (a.getOrNull(5) as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.content ?: v.toString() }
                ?: emptyMap(),
        )
    }

    // [name, category, order, notes, score]
    private fun parseTag(e: JsonElement, file: String): TagRow {
        val a = e as? JsonArray ?: bad(file, e)
        if (a.size < 5) bad(file, e)
        return TagRow(
            name = a[0].jsonPrimitive.content,
            category = a[1].jsonPrimitive.content,
            order = a[2].jsonPrimitive.intOrNull ?: 0,
            notes = a[3].jsonPrimitive.content,
            score = a[4].jsonPrimitive.intOrNull ?: 0,
        )
    }

    private fun tagList(e: JsonElement): List<String> =
        (e as? JsonPrimitive)?.content?.split(' ')?.filter { it.isNotEmpty() } ?: emptyList()

    private fun bad(file: String, e: JsonElement): Nothing =
        throw DictionaryImportException("Unexpected entry in $file: ${e.toString().take(200)}")

    private fun parse(text: String, file: String): JsonElement = try {
        Json.parseToJsonElement(text)
    } catch (e: Exception) {
        throw DictionaryImportException("$file is not valid JSON: ${e.message}", e)
    }

    /** Reads the JSON array in [input] one element at a time, handing on [BATCH] at once. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun forEachBatch(input: java.io.InputStream, file: String, block: (List<JsonElement>) -> Unit) {
        val elements = try {
            Json.decodeToSequence(input, JsonElement.serializer(), kotlinx.serialization.json.DecodeSequenceMode.ARRAY_WRAPPED)
        } catch (e: Exception) {
            throw DictionaryImportException("$file is not valid JSON: ${e.message}", e)
        }
        val batch = ArrayList<JsonElement>(BATCH)
        val iterator = elements.iterator()
        while (true) {
            val next = try {
                if (!iterator.hasNext()) break
                iterator.next()
            } catch (e: kotlinx.serialization.SerializationException) {
                throw DictionaryImportException("$file is not valid JSON: ${e.message}", e)
            }
            batch += next
            if (batch.size == BATCH) { block(batch.toList()); batch.clear() }
        }
        if (batch.isNotEmpty()) block(batch.toList())
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.content

    companion object {
        /** For JMnedict: only names in katakana. Its 600,000 kanji names would crowd ordinary words. */
        fun isKatakanaName(row: TermRow) = row.expression.all { JapaneseText.inKatakanaWord(it) || it == '・' }

        private const val BATCH = 2000
        private val BANK_FILE = Regex("""(term_bank|term_meta_bank|tag_bank|kanji_bank|kanji_meta_bank)_\d+\.json""")
        private fun bankKind(name: String) = name.substringAfterLast('/').substringBeforeLast('_')
        private fun bankNumber(name: String) = name.substringAfterLast('_').removeSuffix(".json").toIntOrNull() ?: 0
    }
}

private fun ZipFile.read(entry: java.util.zip.ZipEntry): String = getInputStream(entry).use { it.readBytes().decodeToString() }

package japreader.core.dict

/** A simple store held in memory: used by the tests; the app uses SqliteTermStore. */
class InMemoryTermStore : DictionarySink, TermStore {
    private val infos = linkedMapOf<Long, DictionaryInfo>()
    private val committed = mutableSetOf<Long>()
    private val terms = mutableListOf<TermRecord>()
    private val byText = hashMapOf<String, MutableList<TermRecord>>()
    private val metas = hashMapOf<String, MutableList<TermMetaRecord>>()
    private val tags = hashMapOf<Long, MutableMap<String, TagRow>>()
    private val kanji = mutableListOf<KanjiRecord>()
    private var nextDictId = 1L
    private var nextTermId = 1L

    override fun beginDictionary(info: DictionaryInfo): Long {
        val id = nextDictId++
        infos[id] = info.copy(id = id, priority = infos.size)
        return id
    }

    override fun addTerms(dictionaryId: Long, terms: List<TermRow>) {
        for (row in terms) {
            val rec = TermRecord(nextTermId++, dictionaryId, row)
            this.terms += rec
            byText.getOrPut(row.expression) { mutableListOf() } += rec
            if (row.reading.isNotEmpty() && row.reading != row.expression) {
                byText.getOrPut(row.reading) { mutableListOf() } += rec
            }
        }
    }

    override fun addTermMeta(dictionaryId: Long, metas: List<TermMetaRow>) {
        for (m in metas) this.metas.getOrPut(m.expression) { mutableListOf() } += TermMetaRecord(dictionaryId, m)
    }

    override fun addTags(dictionaryId: Long, tags: List<TagRow>) {
        val map = this.tags.getOrPut(dictionaryId) { mutableMapOf() }
        for (t in tags) map[t.name] = t
    }

    override fun addKanji(dictionaryId: Long, kanji: List<KanjiRow>) {
        kanji.forEach { this.kanji += KanjiRecord(dictionaryId, it) }
    }

    override fun commitDictionary(dictionaryId: Long) {
        committed += dictionaryId
        val count = terms.count { it.dictionaryId == dictionaryId } + kanji.count { it.dictionaryId == dictionaryId }
        infos[dictionaryId] = infos.getValue(dictionaryId).copy(termCount = count)
    }

    override fun abortDictionary(dictionaryId: Long) {
        infos.remove(dictionaryId)
        terms.removeAll { it.dictionaryId == dictionaryId }
        byText.values.forEach { list -> list.removeAll { it.dictionaryId == dictionaryId } }
        metas.values.forEach { list -> list.removeAll { it.dictionaryId == dictionaryId } }
        tags.remove(dictionaryId)
        kanji.removeAll { it.dictionaryId == dictionaryId }
    }

    private fun visible(dictionaryId: Long) = dictionaryId in committed && infos[dictionaryId]?.enabled == true

    override fun dictionaries() = infos.values.filter { it.id in committed }

    override fun findTerms(texts: Collection<String>) = texts.distinct().flatMap { t ->
        byText[t].orEmpty().filter { visible(it.dictionaryId) }.map { t to it }
    }

    override fun findReadings(expressions: Collection<String>) = expressions.distinct().flatMap { e ->
        byText[e].orEmpty().filter { visible(it.dictionaryId) && it.row.expression == e }
            .map { TermReading(e, it.row.reading, it.row.score, infos.getValue(it.dictionaryId).priority, it.row.rules) }
    }

    override fun findTermMeta(expressions: Collection<String>) = expressions.distinct().flatMap { e ->
        metas[e].orEmpty().filter { visible(it.dictionaryId) }
    }

    override fun findTags(dictionaryId: Long, names: Collection<String>) =
        names.mapNotNull { tags[dictionaryId]?.get(it) }

    override fun findKanji(characters: Collection<String>) =
        kanji.filter { it.row.character in characters && visible(it.dictionaryId) }
}

package japreader.core.dict

/** Where an importer writes a dictionary. */
interface DictionarySink {
    /** Start a new dictionary; returns its id. */
    fun beginDictionary(info: DictionaryInfo): Long
    fun addTerms(dictionaryId: Long, terms: List<TermRow>)
    fun addTermMeta(dictionaryId: Long, metas: List<TermMetaRow>)
    fun addTags(dictionaryId: Long, tags: List<TagRow>)
    fun addKanji(dictionaryId: Long, kanji: List<KanjiRow>)
    /** Import succeeded: make the dictionary visible to lookups. */
    fun commitDictionary(dictionaryId: Long)
    /** Import failed: remove whatever was written. */
    fun abortDictionary(dictionaryId: Long)
}

/** What lookups read. Only enabled, committed dictionaries are searched. */
interface TermStore {
    fun dictionaries(): List<DictionaryInfo>

    /** Terms whose expression or reading equals one of [texts]; pairs of (matched text, record). */
    fun findTerms(texts: Collection<String>): List<Pair<String, TermRecord>>

    /** The readings of terms written exactly as one of [expressions]; much quicker than [findTerms]. */
    fun findReadings(expressions: Collection<String>): List<TermReading>

    /** Metadata (frequency, pitch) for these expressions. */
    fun findTermMeta(expressions: Collection<String>): List<TermMetaRecord>

    fun findTags(dictionaryId: Long, names: Collection<String>): List<TagRow>

    /** Kanji entries for these characters, in dictionary priority order. */
    fun findKanji(characters: Collection<String>): List<KanjiRecord>
}

package japreader.core.dict

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Dictionaries stored in the app's SQLite database. Glossaries are stored
 * deflate-compressed against a per-dictionary preset built from its first term
 * bank ([PresetDictionary]); JMdict is 136 MB of glossary JSON unpacked.
 */
class SqliteTermStore(context: Context, name: String = "dictionaries.db") : DictionarySink, TermStore {

    private val helper = object : SQLiteOpenHelper(context, name, null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE dictionaries (
                    id INTEGER PRIMARY KEY, title TEXT NOT NULL, revision TEXT NOT NULL, format INTEGER NOT NULL,
                    author TEXT, attribution TEXT, description TEXT, url TEXT, source_lang TEXT, target_lang TEXT,
                    sequenced INTEGER NOT NULL, priority INTEGER NOT NULL, enabled INTEGER NOT NULL,
                    committed INTEGER NOT NULL DEFAULT 0, term_count INTEGER NOT NULL DEFAULT 0, preset BLOB)""",
            )
            db.execSQL(
                """CREATE TABLE terms (
                    id INTEGER PRIMARY KEY, dict_id INTEGER NOT NULL, expression TEXT NOT NULL, reading TEXT NOT NULL,
                    def_tags TEXT NOT NULL, rules TEXT NOT NULL, score INTEGER NOT NULL, glossary BLOB NOT NULL,
                    sequence INTEGER NOT NULL, term_tags TEXT NOT NULL)""",
            )
            db.execSQL("CREATE INDEX terms_expression ON terms(expression)")
            db.execSQL("CREATE INDEX terms_reading ON terms(reading)")
            db.execSQL("CREATE TABLE term_meta (dict_id INTEGER NOT NULL, expression TEXT NOT NULL, mode TEXT NOT NULL, data TEXT NOT NULL)")
            db.execSQL("CREATE INDEX term_meta_expression ON term_meta(expression)")
            db.execSQL(
                """CREATE TABLE tags (dict_id INTEGER NOT NULL, name TEXT NOT NULL, category TEXT NOT NULL,
                    ord INTEGER NOT NULL, notes TEXT NOT NULL, score INTEGER NOT NULL, PRIMARY KEY (dict_id, name))""",
            )
            createKanjiTable(db)
        }

        // Version 2 added kanji (KANJIDIC).
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createKanjiTable(db)
        }

        private fun createKanjiTable(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS kanji (dict_id INTEGER NOT NULL, character TEXT NOT NULL, onyomi TEXT NOT NULL,
                    kunyomi TEXT NOT NULL, tags TEXT NOT NULL, meanings TEXT NOT NULL, stats TEXT NOT NULL)""",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS kanji_character ON kanji(character)")
        }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    /** Compression presets by dictionary id (an empty array = none). */
    private val presets = HashMap<Long, ByteArray>()

    private fun preset(dictionaryId: Long): ByteArray = synchronized(presets) {
        presets.getOrPut(dictionaryId) {
            db.rawQuery("SELECT preset FROM dictionaries WHERE id = ?", arrayOf(dictionaryId.toString())).use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getBlob(0) else ByteArray(0)
            }
        }
    }

    init {
        // Imports interrupted (app killed) leave uncommitted rows: remove them.
        db.query("dictionaries", arrayOf("id"), "committed = 0", null, null, null, null).use { c ->
            while (c.moveToNext()) abortDictionary(c.getLong(0))
        }
    }

    // --- DictionarySink ---

    override fun beginDictionary(info: DictionaryInfo): Long {
        val nextPriority = db.rawQuery("SELECT COALESCE(MAX(priority) + 1, 0) FROM dictionaries", null)
            .use { it.moveToFirst(); it.getInt(0) }
        return db.insertOrThrow("dictionaries", null, ContentValues().apply {
            put("title", info.title); put("revision", info.revision); put("format", info.format)
            put("author", info.author); put("attribution", info.attribution); put("description", info.description)
            put("url", info.url); put("source_lang", info.sourceLanguage); put("target_lang", info.targetLanguage)
            put("sequenced", if (info.sequenced) 1 else 0); put("priority", nextPriority); put("enabled", 1)
        })
    }

    override fun addTerms(dictionaryId: Long, terms: List<TermRow>) = inTransaction {
        // The first batch of a dictionary sets its compression preset.
        if (preset(dictionaryId).isEmpty() && terms.isNotEmpty()) {
            val built = PresetDictionary.build(terms.map { it.glossaryJson })
            db.update("dictionaries", ContentValues().apply { put("preset", built) }, "id = ?", arrayOf(dictionaryId.toString()))
            synchronized(presets) { presets[dictionaryId] = built }
        }
        val preset = preset(dictionaryId)
        val st = db.compileStatement(
            "INSERT INTO terms (dict_id, expression, reading, def_tags, rules, score, glossary, sequence, term_tags) VALUES (?,?,?,?,?,?,?,?,?)",
        )
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            for (t in terms) {
                st.clearBindings()
                st.bindLong(1, dictionaryId)
                st.bindString(2, t.expression)
                st.bindString(3, t.reading)
                st.bindString(4, t.definitionTags.joinToString(" "))
                st.bindString(5, t.rules.joinToString(" "))
                st.bindLong(6, t.score.toLong())
                st.bindBlob(7, deflate(deflater, preset, t.glossaryJson))
                st.bindLong(8, t.sequence)
                st.bindString(9, t.termTags.joinToString(" "))
                st.executeInsert()
            }
        } finally {
            deflater.end()
            st.close()
        }
    }

    override fun addTermMeta(dictionaryId: Long, metas: List<TermMetaRow>) = inTransaction {
        val st = db.compileStatement("INSERT INTO term_meta (dict_id, expression, mode, data) VALUES (?,?,?,?)")
        try {
            for (m in metas) {
                st.clearBindings()
                st.bindLong(1, dictionaryId); st.bindString(2, m.expression); st.bindString(3, m.mode); st.bindString(4, m.dataJson)
                st.executeInsert()
            }
        } finally {
            st.close()
        }
    }

    override fun addTags(dictionaryId: Long, tags: List<TagRow>) = inTransaction {
        for (t in tags) {
            db.insertWithOnConflict("tags", null, ContentValues().apply {
                put("dict_id", dictionaryId); put("name", t.name); put("category", t.category)
                put("ord", t.order); put("notes", t.notes); put("score", t.score)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    override fun addKanji(dictionaryId: Long, kanji: List<KanjiRow>) = inTransaction {
        val st = db.compileStatement(
            "INSERT INTO kanji (dict_id, character, onyomi, kunyomi, tags, meanings, stats) VALUES (?,?,?,?,?,?,?)",
        )
        try {
            for (k in kanji) {
                st.clearBindings()
                st.bindLong(1, dictionaryId); st.bindString(2, k.character)
                st.bindString(3, k.onyomi.joinToString(" ")); st.bindString(4, k.kunyomi.joinToString(" "))
                st.bindString(5, k.tags.joinToString(" "))
                st.bindString(6, JsonArray(k.meanings.map { JsonPrimitive(it) }).toString())
                st.bindString(7, JsonObject(k.stats.mapValues { JsonPrimitive(it.value) }).toString())
                st.executeInsert()
            }
        } finally {
            st.close()
        }
    }

    override fun commitDictionary(dictionaryId: Long) {
        val arg = arrayOf(dictionaryId.toString())
        val count = db.rawQuery(
            "SELECT (SELECT COUNT(*) FROM terms WHERE dict_id = ?) + (SELECT COUNT(*) FROM kanji WHERE dict_id = ?)",
            arg + arg,
        ).use { it.moveToFirst(); it.getInt(0) }
        db.update("dictionaries", ContentValues().apply { put("committed", 1); put("term_count", count) },
            "id = ?", arrayOf(dictionaryId.toString()))
    }

    override fun abortDictionary(dictionaryId: Long) = deleteDictionary(dictionaryId)

    // --- Management ---

    fun deleteDictionary(dictionaryId: Long) = inTransaction {
        val arg = arrayOf(dictionaryId.toString())
        for (table in listOf("terms", "term_meta", "tags", "kanji")) db.delete(table, "dict_id = ?", arg)
        db.delete("dictionaries", "id = ?", arg)
        synchronized(presets) { presets.remove(dictionaryId) }
    }

    fun setEnabled(dictionaryId: Long, enabled: Boolean) {
        db.update("dictionaries", ContentValues().apply { put("enabled", if (enabled) 1 else 0) },
            "id = ?", arrayOf(dictionaryId.toString()))
    }

    /** Set the order dictionaries appear in results: [orderedIds] first to last. */
    fun setOrder(orderedIds: List<Long>) = inTransaction {
        orderedIds.forEachIndexed { i, id ->
            db.update("dictionaries", ContentValues().apply { put("priority", i) }, "id = ?", arrayOf(id.toString()))
        }
    }

    // --- TermStore ---

    override fun dictionaries(): List<DictionaryInfo> =
        db.rawQuery("SELECT * FROM dictionaries WHERE committed = 1 ORDER BY priority", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    DictionaryInfo(
                        id = c.long("id"), title = c.str("title")!!, revision = c.str("revision")!!, format = c.int("format"),
                        author = c.str("author"), attribution = c.str("attribution"), description = c.str("description"),
                        url = c.str("url"), sourceLanguage = c.str("source_lang"), targetLanguage = c.str("target_lang"),
                        sequenced = c.int("sequenced") == 1, priority = c.int("priority"), enabled = c.int("enabled") == 1,
                        termCount = c.int("term_count"),
                    ),
                )
            }
        }

    override fun findTerms(texts: Collection<String>): List<Pair<String, TermRecord>> {
        val out = mutableListOf<Pair<String, TermRecord>>()
        val inflater = Inflater()
        try {
            for (chunk in texts.distinct().chunked(MAX_PARAMS)) {
                for (column in listOf("expression", "reading")) {
                    val sql = """SELECT t.* FROM terms t JOIN dictionaries d ON d.id = t.dict_id
                        WHERE d.enabled = 1 AND d.committed = 1 AND t.$column IN (${chunk.joinToString(",") { "?" }})""" +
                        // A reading equal to the expression was already found by the expression query.
                        if (column == "reading") " AND t.reading != t.expression" else ""
                    db.rawQuery(sql, chunk.toTypedArray()).use { c ->
                        while (c.moveToNext()) out += c.str(column)!! to termRecord(c, inflater)
                    }
                }
            }
        } finally {
            inflater.end()
        }
        return out
    }

    override fun findReadings(expressions: Collection<String>): List<TermReading> = buildList {
        for (chunk in expressions.distinct().chunked(MAX_PARAMS)) {
            val sql = """SELECT t.expression, t.reading, t.score, d.priority, t.rules FROM terms t JOIN dictionaries d ON d.id = t.dict_id
                WHERE d.enabled = 1 AND d.committed = 1 AND t.expression IN (${chunk.joinToString(",") { "?" }})"""
            db.rawQuery(sql, chunk.toTypedArray()).use { c ->
                while (c.moveToNext()) add(TermReading(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getString(4).split(' ').filter { it.isNotEmpty() }))
            }
        }
    }

    override fun findTermMeta(expressions: Collection<String>): List<TermMetaRecord> = buildList {
        for (chunk in expressions.distinct().chunked(MAX_PARAMS)) {
            val sql = """SELECT m.* FROM term_meta m JOIN dictionaries d ON d.id = m.dict_id
                WHERE d.enabled = 1 AND d.committed = 1 AND m.expression IN (${chunk.joinToString(",") { "?" }})"""
            db.rawQuery(sql, chunk.toTypedArray()).use { c ->
                while (c.moveToNext()) add(TermMetaRecord(c.long("dict_id"), TermMetaRow(c.str("expression")!!, c.str("mode")!!, c.str("data")!!)))
            }
        }
    }

    override fun findTags(dictionaryId: Long, names: Collection<String>): List<TagRow> = buildList {
        for (chunk in names.distinct().chunked(MAX_PARAMS - 1)) {
            val sql = "SELECT * FROM tags WHERE dict_id = ? AND name IN (${chunk.joinToString(",") { "?" }})"
            db.rawQuery(sql, arrayOf(dictionaryId.toString()) + chunk).use { c ->
                while (c.moveToNext()) add(TagRow(c.str("name")!!, c.str("category")!!, c.int("ord"), c.str("notes")!!, c.int("score")))
            }
        }
    }

    override fun findKanji(characters: Collection<String>): List<KanjiRecord> = buildList {
        for (chunk in characters.distinct().chunked(MAX_PARAMS)) {
            val sql = """SELECT k.* FROM kanji k JOIN dictionaries d ON d.id = k.dict_id
                WHERE d.enabled = 1 AND d.committed = 1 AND k.character IN (${chunk.joinToString(",") { "?" }})
                ORDER BY d.priority"""
            db.rawQuery(sql, chunk.toTypedArray()).use { c ->
                while (c.moveToNext()) add(
                    KanjiRecord(
                        c.long("dict_id"),
                        KanjiRow(
                            character = c.str("character")!!,
                            onyomi = c.str("onyomi")!!.split(' ').filter { it.isNotEmpty() },
                            kunyomi = c.str("kunyomi")!!.split(' ').filter { it.isNotEmpty() },
                            tags = c.str("tags")!!.split(' ').filter { it.isNotEmpty() },
                            meanings = Json.parseToJsonElement(c.str("meanings")!!).jsonArray.map { it.jsonPrimitive.content },
                            stats = Json.parseToJsonElement(c.str("stats")!!).jsonObject.mapValues { it.value.jsonPrimitive.content },
                        ),
                    ),
                )
            }
        }
    }

    fun close() = helper.close()

    // --- Helpers ---

    private fun termRecord(c: Cursor, inflater: Inflater) = TermRecord(
        id = c.long("id"),
        dictionaryId = c.long("dict_id"),
        row = TermRow(
            expression = c.str("expression")!!,
            reading = c.str("reading")!!,
            definitionTags = c.str("def_tags")!!.split(' ').filter { it.isNotEmpty() },
            rules = c.str("rules")!!.split(' ').filter { it.isNotEmpty() },
            score = c.int("score"),
            glossaryJson = inflate(inflater, preset(c.long("dict_id")), c.getBlob(c.getColumnIndexOrThrow("glossary"))),
            sequence = c.long("sequence"),
            termTags = c.str("term_tags")!!.split(' ').filter { it.isNotEmpty() },
        ),
    )

    private inline fun inTransaction(block: () -> Unit) {
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.str(col: String): String? = getString(getColumnIndexOrThrow(col))
    private fun Cursor.int(col: String): Int = getInt(getColumnIndexOrThrow(col))
    private fun Cursor.long(col: String): Long = getLong(getColumnIndexOrThrow(col))

    private companion object {
        /** Older SQLite builds (Android 8–10) allow at most 999 bound parameters per query. */
        const val MAX_PARAMS = 500

        fun deflate(deflater: Deflater, preset: ByteArray, text: String): ByteArray {
            deflater.reset()
            if (preset.isNotEmpty()) deflater.setDictionary(preset)
            deflater.setInput(text.encodeToByteArray())
            deflater.finish()
            val out = ByteArrayOutputStream(text.length / 3 + 16)
            val buf = ByteArray(4096)
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
            return out.toByteArray()
        }

        fun inflate(inflater: Inflater, preset: ByteArray, data: ByteArray): String {
            inflater.reset()
            inflater.setInput(data)
            val out = ByteArrayOutputStream(data.size * 4)
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && inflater.needsDictionary()) {
                    inflater.setDictionary(preset)
                    continue
                }
                if (n == 0 && inflater.needsInput()) error("Truncated glossary data")
                out.write(buf, 0, n)
            }
            return out.toByteArray().decodeToString()
        }
    }
}

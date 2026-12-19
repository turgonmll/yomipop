package japreader.core

import japreader.core.deinflect.Deinflector
import japreader.core.dict.InMemoryTermStore
import japreader.core.dict.YomitanImporter
import org.junit.Assume.assumeTrue
import java.io.File

/** Shared test inputs: the exported Yomitan rules and JMdict (tools/fetch-test-data.sh). */
object TestData {
    val root = File(System.getProperty("japreader.root") ?: ".")
    val transformsFile = File(root, "core/src/main/assets/ja-transforms.json")
    val jmdictZip = File(root, "testdata/JMdict_english.zip")

    val deinflector: Deinflector by lazy { Deinflector.fromJson(transformsFile.readText()) }

    /** JMdict imported once for all tests (takes several seconds). */
    val jmdict: InMemoryTermStore by lazy {
        InMemoryTermStore().also { YomitanImporter(it).import(jmdictZip) }
    }

    fun requireJmdict() = assumeTrue("Run tools/fetch-test-data.sh first", jmdictZip.exists())
    fun requireTransforms() = assumeTrue("Run tools/export-transforms.mjs first", transformsFile.exists())
}

package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishedTest {
    private fun book(vararg credits: String) = Doc.fromText("", "題").copy(paragraphs = listOf("本文。1999（平成11）年のこと。") + credits, book = true)

    @Test fun everyBookInTheListHasADate() {
        for (b in BUNDLED_BOOKS) {
            assertTrue(b.title, Regex("""\d{4}(–\d{2})?""").matches(b.published))
            assertEquals("Published ${b.published}", publishedLabel(Doc.fromText("", b.title, b.url).copy(book = true)))
        }
    }

    @Test fun readFromAozoraCredits() {
        assertEquals("Published 1932", publishedLabel(book("底本：「新美南吉童話集」岩波文庫", "1996（平成8）年7月16日発行第1刷", "初出：「赤い鳥」", "1932（昭和7）年1月号", "入力：林裕司", "1998年10月23日公開")))
        assertEquals("Published 1988–1992", publishedLabel(book("底本：「本」", "1992（平成4）年10月7日", "初出：甲「誌」", "1992（平成4）年6月号", "乙「誌」", "1988（昭和63）年12月号", "※注")))
        // Only an edition is known: say so.
        assertEquals("1975 edition", publishedLabel(book("底本：「全集3」", "1988（昭和63）年10月25日", "底本の親本：「全集」", "1975（昭和50）年6月〜1976（昭和51）年6月", "入力：金川")))
        assertEquals("1989 edition", publishedLabel(book("底本：「夜」", "1989（平成元）年6月15日", "入力：水口")))
    }

    @Test fun unknownDates() {
        assertNull(publishedLabel(book()))
        assertNull(publishedLabel(book("底本：「本」", "入力：人").copy(book = false)))
    }

    @Test fun plainFileFromAnAuthorsSite() {
        val doc = bookFromBytes("題名。\n　　　\n名前\n\n　本文です。\n（了）\n".toByteArray(), "題名。", "名前")
        assertEquals("題名。", doc.title)
        assertEquals(listOf("本文です。", "（了）"), doc.paragraphs)
    }
}

package com.shaurya.shopfront.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQueryTest {
    @Test fun english() = assertEquals("gel* pen*", FtsQuery.from("gel pen"))
    @Test fun hindi() = assertEquals("नीला* पेन*", FtsQuery.from("नीला  पेन"))
    @Test fun hindiVowelSignsSurvive() = assertEquals("नीला*", FtsQuery.from("नीला"))
    @Test fun quotesAndStarsStripped() = assertEquals("pen*", FtsQuery.from("\"pen*"))
    @Test fun punctuationBecomesSpace() = assertEquals("a* b*", FtsQuery.from("a-b"))
    @Test fun zwjAndZwnjAreDroppedNotSplit() = assertEquals("क्षत्रिय*", FtsQuery.from("क्\u200Dषत्रि\u200Cय"))
    @Test fun nfcNormalised() = assertEquals("\u00E9*", FtsQuery.from("e\u0301"))
    @Test fun blankIsNull() = assertNull(FtsQuery.from("   "))
    @Test fun onlyPunctuationIsNull() = assertNull(FtsQuery.from("\"*()"))
}

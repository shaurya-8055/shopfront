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
    @Test fun blankIsNull() = assertNull(FtsQuery.from("   "))
    @Test fun onlyPunctuationIsNull() = assertNull(FtsQuery.from("\"*()"))
}

package com.shaurya.shopfront.update

import com.shaurya.shopfront.data.net.AppLatestDto
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateDecisionTest {
    private fun feed(version: Int, min: Int) = AppLatestDto(version, "v", "http://x/a.apk", "00", null, min)

    @Test fun equalIsNone() = assertEquals(Decision.None, UpdateDecision.decide(5, feed(5, 1)))
    @Test fun olderFeedIsNone() = assertEquals(Decision.None, UpdateDecision.decide(6, feed(5, 1)))
    @Test fun newerIsOptional() = assertEquals(Decision.Optional, UpdateDecision.decide(5, feed(6, 1)))
    @Test fun belowMinIsRequired() = assertEquals(Decision.Required, UpdateDecision.decide(3, feed(6, 4)))
    @Test fun atMinIsOptional() = assertEquals(Decision.Optional, UpdateDecision.decide(4, feed(6, 4)))
    @Test fun malformedFeedNeverBlocksOrDowngrades() = assertEquals(Decision.None, UpdateDecision.decide(5, feed(3, 10)))
    @Test fun nullFeedIsNone() = assertEquals(Decision.None, UpdateDecision.decide(5, null))
}

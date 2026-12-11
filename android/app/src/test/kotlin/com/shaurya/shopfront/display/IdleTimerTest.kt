package com.shaurya.shopfront.display

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class IdleTimerTest {
    private var t = 0L
    private val timer = IdleTimer { t }

    @Test fun detailIsActiveAt59s(): Unit = runBlocking {
        t = 59_000
        assertEquals(IdleState.Active, timer.state(onDetail = true))
    }

    @Test fun detailReturnsHomeAt60s(): Unit = runBlocking {
        t = 60_000
        assertEquals(IdleState.ReturnHome, timer.state(onDetail = true))
    }

    @Test fun homeDoesNotReturnHomeAt60s(): Unit = runBlocking {
        t = 60_000
        assertEquals(IdleState.Active, timer.state(onDetail = false))
    }

    @Test fun slideshowAt90sAnywhere(): Unit = runBlocking {
        t = 90_000
        assertEquals(IdleState.Slideshow, timer.state(onDetail = false))
        assertEquals(IdleState.Slideshow, timer.state(onDetail = true))
    }

    @Test fun touchResets(): Unit = runBlocking {
        t = 80_000
        timer.onTouch()
        t = 139_000
        assertEquals(IdleState.Active, timer.state(onDetail = true))
        t = 140_000
        assertEquals(IdleState.ReturnHome, timer.state(onDetail = true))
    }
}

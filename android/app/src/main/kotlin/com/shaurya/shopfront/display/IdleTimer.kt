package com.shaurya.shopfront.display

enum class IdleState { Active, ReturnHome, Slideshow }

/** Pure idle clock. [now] is in milliseconds. ReturnHome applies only on the detail screen (S11). */
class IdleTimer(private val now: () -> Long) {
    private var last = now()

    fun onTouch() { last = now() }

    fun state(onDetail: Boolean): IdleState {
        val idle = now() - last
        return when {
            idle >= SLIDESHOW_MS -> IdleState.Slideshow
            onDetail && idle >= RETURN_HOME_MS -> IdleState.ReturnHome
            else -> IdleState.Active
        }
    }

    companion object {
        const val RETURN_HOME_MS = 60_000L
        const val SLIDESHOW_MS = 90_000L
    }
}

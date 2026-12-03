package com.musictracker.app.widget

/**
 * Shared deep-link route constants for Collecto home screen widgets.
 *
 * [EXTRA_OPEN_ROUTE] matches `WeeklyDigestWorker.EXTRA_OPEN_ROUTE` so [com.musictracker.app.MainActivity]
 * can route widget taps and digest notifications through a single intent extra.
 */
object CollectoWidgetRoutes {
    const val EXTRA_OPEN_ROUTE = "open_route"
    const val ROUTE_HOME = "home"
    const val ROUTE_STATS = "stats"
    const val ROUTE_DISCOVER = "discover"
    const val ROUTE_CALENDAR = "calendar"
}

package com.musictracker.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.musictracker.app.MainActivity

/**
 * Route constants and unique-URI Intent builder for widget deep-link navigation.
 *
 * Each route uses a distinct `collecto://widget/<route>` data URI so Android's
 * [android.app.PendingIntent] matching never collides multiple widget buttons
 * onto the same destination.
 */
object CollectoWidgetRoutes {
    const val ACTION_OPEN_ROUTE = "com.musictracker.app.ACTION_OPEN_WIDGET_ROUTE"
    const val EXTRA_OPEN_ROUTE = "open_route"
    const val ROUTE_HOME = "home"
    const val ROUTE_STATS = "stats"
    const val ROUTE_DISCOVER = "discover"
    const val ROUTE_CALENDAR = "calendar"

    fun buildLaunchIntent(context: Context, route: String): Intent =
        Intent(context.applicationContext, MainActivity::class.java).apply {
            action = ACTION_OPEN_ROUTE
            data = Uri.parse("collecto://widget/$route")
            putExtra(EXTRA_OPEN_ROUTE, route)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
}

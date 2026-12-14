package com.test.island.dynamic.android

import android.content.Context
import app.tigerduck.liveupdates.LiveUpdate
import app.tigerduck.liveupdates.LiveUpdateIcon
import app.tigerduck.liveupdates.LiveUpdates

// ---------------------------------------------------------------------------
// Library lane
//
// Every other lane builds its notification by hand, to see what a skin does
// with each extra. This one builds nothing: it describes one countdown and
// hands it to live-updates-compat, as an app using the library would, so what
// shows on screen is what the published library does on this phone: the
// Samsung extra, the minutes as text and their redraws, vivo's SuperX
// countdown, the icon each island needs, and the timeout past the end.
//
// It has its own notification id, so it can run beside a raw lane.
// ---------------------------------------------------------------------------

/** The Library lane's notification id. The raw lanes share NOTIFICATION_ID. */
const val LIBRARY_NOTIFICATION_ID = 8892

/** The notification color, which the library gives the icon it makes for ColorOS's and MagicOS's islands. */
private const val LIBRARY_LANE_COLOR = 0xFF6750A4.toInt()

/** Posts a ten-minute countdown through the library, once. Posting again starts it over. */
fun postLibraryLane(context: Context) {
    LiveUpdates.post(
        context,
        LiveUpdate(
            id = LIBRARY_NOTIFICATION_ID,
            channelId = CHANNEL_ID,
            title = "IslandCheck library",
            text = "Lane: library",
            details = listOf("live-updates-compat ${LiveUpdates.VERSION}"),
            countdownTo = System.currentTimeMillis() + COUNTDOWN_MS,
            tapIntent = openApp(context),
            // One vector, as the library asks for: it makes each island's
            // variant from it at run time.
            icon = LiveUpdateIcon(R.drawable.ic_library_lane),
            color = LIBRARY_LANE_COLOR,
        ),
    )
}

/** Takes the Library lane down, whichever path it went up on. */
fun cancelLibraryLane(context: Context) {
    LiveUpdates.cancel(context, LIBRARY_NOTIFICATION_ID)
}

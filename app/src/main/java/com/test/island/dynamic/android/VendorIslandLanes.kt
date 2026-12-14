package com.test.island.dynamic.android

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import org.json.JSONObject

// ---------------------------------------------------------------------------
// Countdown lanes
//
// The vivo, Xiaomi and OPPO islands show an AOSP Live Update's short critical
// text as a fixed string and never read its chronometer, yet their own clock
// apps run a countdown there that ticks every second. These lanes post one
// countdown, once, and leave it alone, so whatever ticks on screen is the
// island counting by itself. Each vendor lane copies what that vendor's clock
// app sends, as read from the decompiled clock and SystemUI APKs (2026-12-14):
//
//   countdown      plain AOSP: chronometer + `when`, no short critical text
//   superx         vivo OriginOS: the clock's `notification.superx.*` extras
//   superx_ongoing the same, ongoing (not swipeable) but not promoted
//   superx_promoted the same on an ongoing post that requests promotion, as an
//                  app with an AOSP Live Update would first try it
//   focus          Xiaomi HyperOS: the clock's `miui.focus.param` (焦點通知)
//   oplus_capsule  OPPO ColorOS: the lite-OS `oplus.livealert.capsule` extra
//
// What each SystemUI checks, and what lives beyond it, is in the README.
// ---------------------------------------------------------------------------

const val MODE_COUNTDOWN = "countdown"
const val MODE_SUPERX = "superx"
const val MODE_SUPERX_ONGOING = "superx_ongoing"
const val MODE_SUPERX_PROMOTED = "superx_promoted"
const val MODE_FOCUS = "focus"
const val MODE_OPLUS_CAPSULE = "oplus_capsule"

private val COUNTDOWN_MODES = setOf(MODE_COUNTDOWN, MODE_SUPERX, MODE_SUPERX_ONGOING, MODE_SUPERX_PROMOTED, MODE_FOCUS, MODE_OPLUS_CAPSULE)

/** Whether [mode] posts a countdown once, rather than a progress bar re-posted every second. */
fun isCountdownMode(mode: String): Boolean = mode in COUNTDOWN_MODES

/** Whether [mode] sends vivo's SuperX extras, which the vivo clock posts under [SUPERX_TAG]. */
fun isSuperXMode(mode: String): Boolean =
    mode == MODE_SUPERX || mode == MODE_SUPERX_ONGOING || mode == MODE_SUPERX_PROMOTED

/** The vivo clock posts under this tag; SystemUI may key on it. */
const val SUPERX_TAG = "VIVO_SUPERX_TAG"

/** Ten minutes: long enough to watch, short enough to see it reach zero. */
const val COUNTDOWN_MS = 10 * 60_000L

private fun icon(context: Context) = Icon.createWithResource(context, android.R.drawable.ic_dialog_info)

internal fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    },
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

/**
 * A countdown to [endMs] (wall clock), for one of the [COUNTDOWN_MODES].
 *
 * Every lane keeps the AOSP countdown (chronometer counting down to `when`), so
 * a skin that reads it shows it; none sets short critical text, which the AOSP
 * chip would put ahead of the chronometer.
 */
fun buildCountdownNotification(context: Context, mode: String, endMs: Long): Notification {
    val remaining = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
    val builder = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("IslandCheck countdown")
        .setContentText("Lane: $mode")
        .setContentIntent(openApp(context))
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setWhen(endMs)
        .setShowWhen(true)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)

    when (mode) {
        // The vivo clock posts it neither ongoing nor promoted: the island is
        // SuperX's own pipeline, not AOSP's.
        MODE_SUPERX -> builder.setOngoing(false).addExtras(superXExtras(context, remaining))
        MODE_SUPERX_ONGOING -> builder.setOngoing(true)
            .addExtras(superXExtras(context, remaining))
        MODE_SUPERX_PROMOTED -> builder.setOngoing(true).setRequestPromotedOngoing(true)
            .addExtras(superXExtras(context, remaining))
        MODE_FOCUS -> builder.setOngoing(true).setRequestPromotedOngoing(true)
            .addExtras(focusExtras(context, endMs, remaining))
        MODE_OPLUS_CAPSULE -> builder.setOngoing(true).setRequestPromotedOngoing(true)
            .addExtras(oplusCapsuleExtras(endMs))
        else -> builder.setOngoing(true).setRequestPromotedOngoing(true)
    }
    return builder.build()
}

// ---------------------------------------------------------------------------
// vivo SuperX
//
// From the clock's TimerNotificationUtils: the countdown is a JSON string whose
// `base` is SystemClock.elapsedRealtime() at the end and `countDown` true, and
// the same string fills the title, capsule, short-info and island slots.
// SystemUI's SuperXUtils.isSuperXNotification wants operation 0..2 and template
// in {1..5, 7, 8, 9}, and checks no package. The framework may still refuse:
// on an accepted post it adds SUPERX_VALUE=true to the extras.
// ---------------------------------------------------------------------------

private fun superXExtras(context: Context, remainingMs: Long): Bundle {
    val countdown = JSONObject()
        .put("base", SystemClock.elapsedRealtime() + remainingMs)
        .put("countDown", true)
        .put("started", true)
        .put("elapsedFormatS", "%1\$d")
        .put("elapsedFormatMS", "%1\$02d:%2\$02d")
        .put("elapsedFormatHMS", "%1\$02d:%2\$02d:%3\$02d")
        .put("minUnit", "M")
        .put("contentFormat", "%s")
        .toString()
    val icon = icon(context)
    val baseInfos = Bundle().apply {
        putParcelable("notification.superx.baseInfos.icon", icon)
        putString("notification.superx.baseInfos.title", countdown)
        putString("notification.superx.baseInfos.content", "IslandCheck")
        putInt("notification.superx.baseInfos.subInfo", 4)
        putParcelableArrayList("notification.superx.baseInfos.subImageList", ArrayList<Parcelable>())
        putParcelableArrayList("notification.superx.baseInfos.subInfoClickRespList", ArrayList<Parcelable>())
    }
    return Bundle().apply {
        putInt("notification.superx.operation", 0)
        putInt("notification.superx.template", 4)
        putBoolean("notification.superx.showNotify", true)
        putBoolean("notification.superx.islandNotify", false)
        putBoolean("notification.superx.sound", false)
        putString("notification.superx.scene", "TIMER")
        putInt("notification.superx.displays", 273)
        putParcelable("notification.superx.clickResp", openApp(context))
        putBundle("notification.superx.baseInfos", baseInfos)
        putBundle("notification.superx.capsule", Bundle().apply {
            putInt("notification.superx.capsule.state", 1)
            putParcelable("notification.superx.capsule.icon", icon)
            putString("notification.superx.capsule.content", countdown)
            putInt("notification.superx.capsule.showTime", -1)
        })
        putBundle("notification.superx.shortInfos", Bundle().apply {
            putParcelable("notification.superx.shortInfos.image", icon)
            putParcelable("notification.superx.shortInfos.OriginBImage", icon)
            putString("notification.superx.shortInfos.coreInfoShort", countdown)
            putString("notification.superx.shortInfos.describeShort", "IslandCheck")
        })
        putBundle("notification.superx.island", Bundle().apply {
            putInt("island.superx.leftTemplate", 1)
            putInt("island.superx.rightTemplate", 4)
            putInt("island.superx.showTime", -1)
            putString("island.superx.landingInfo", "{ mType: \"app\", mPkgName: \"${context.packageName}\"}")
            putBundle("island.superx.leftInfo", Bundle().apply { putParcelable("island.superx.leftInfo.icon", icon) })
            putBundle("island.superx.rightInfo", Bundle().apply { putString("island.superx.rightInfo.content", countdown) })
            putBundle("island.superx.baseInfos", baseInfos)
        })
    }
}

// ---------------------------------------------------------------------------
// Xiaomi focus notification (焦點通知)
//
// From the deskclock's NotificationUtil: `miui.focus.param` carries a timerInfo
// whose timerWhen is the wall-clock end, and `miui.focus.rvBar` a RemoteViews
// Chronometer that ticks by itself. SystemUI only takes a post the framework
// has marked `miui.focus.isFocus`, so that extra appearing in dumpsys is the
// sign this app was let in.
// ---------------------------------------------------------------------------

private fun focusExtras(context: Context, endMs: Long, remainingMs: Long): Bundle {
    val now = System.currentTimeMillis()
    val timerInfo = JSONObject()
        .put("timerType", -1)
        .put("timerWhen", endMs)
        .put("timerSystemCurrent", now)
        .put("timerTotal", COUNTDOWN_MS)
    val v2 = JSONObject()
        .put("protocol", 1)
        .put("updatable", true)
        .put("enableFloat", false)
        .put("ticker", "IslandCheck")
        .put("business", "countdown")
        .put("highlightInfo", JSONObject()
            .put("timerInfo", timerInfo)
            .put("subContent", "IslandCheck")
            .put("picFunction", "miui.focus.pic_app"))
        .put("param_island", JSONObject()
            .put("islandProperty", 1)
            .put("islandOrder", true)
            .put("bigIslandArea", JSONObject()
                .put("imageTextInfoLeft", JSONObject()
                    .put("type", 1)
                    .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_app")))
                .put("sameWidthDigitInfo", JSONObject().put("timerInfo", timerInfo)))
            .put("smallIslandArea", JSONObject()
                .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_app")))
            .put("islandTimeout", 43200))
    val param = JSONObject()
        .put("protocol", 1)
        .put("scene", "timer")
        .put("ticker", "IslandCheck")
        .put("content", "IslandCheck countdown")
        .put("timerType", -1)
        .put("timerWhen", endMs)
        .put("timerSystemCurrent", now)
        .put("timerTotal", COUNTDOWN_MS)
        .put("enableFloat", false)
        .put("updatable", true)
        .put("param_v2", v2)
    val bar = RemoteViews(context.packageName, R.layout.island_bar).apply {
        setChronometer(R.id.island_bar_chronometer, SystemClock.elapsedRealtime() + remainingMs, null, true)
        setChronometerCountDown(R.id.island_bar_chronometer, true)
    }
    return Bundle().apply {
        putString("miui.focus.param", param.toString())
        putBundle("miui.focus.pics", Bundle().apply { putParcelable("miui.focus.pic_app", icon(context)) })
        putParcelable("miui.focus.rvBar", bar)
        putParcelable("miui.focus.rvBarNight", bar)
    }
}

// ---------------------------------------------------------------------------
// OPPO live alert capsule
//
// The ColorOS clock feeds its capsule through OPPO's Seedling card service,
// which needs an OPPO-signed card, so a third-party app cannot copy that. Its
// lite-OS path instead sends a promoted notification with this capsule extra,
// whose `when` and `countDown` describe a ticking countdown. It is on only
// where `oplus.software.support_lite_livealert` is, so this is a long shot.
// ---------------------------------------------------------------------------

private fun oplusCapsuleExtras(endMs: Long): Bundle = Bundle().apply {
    putString(
        "oplus.livealert.capsule",
        JSONObject().put(
            "capsuleData",
            JSONObject()
                .put("type", "t_sym")
                .put("lastTitle", JSONObject()
                    .put("when", endMs)
                    .put("countDown", true)
                    .put("started", true)
                    .put("showMs", false)),
        ).toString(),
    )
}

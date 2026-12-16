package com.example.daytrack.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.daytrack.MainActivity
import com.example.daytrack.R
import androidx.core.graphics.drawable.toBitmap
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.widget.buddyDrawable
import java.time.LocalDate

/**
 * Notification channels and builders.
 *
 * Channel settings (sound, importance) cannot be changed after a channel is created.
 * If they change in code, uninstall the app and install it again.
 */
object Notifications {
    /** Silent since Phase 8: the sound is played by [MorningAlarmService]. A new id, because a channel's sound cannot change. */
    const val CHANNEL_MORNING = "morning_plan_v2"
    private const val OLD_CHANNEL_MORNING = "morning_plan"
    const val CHANNEL_CHECK_INS = "check_ins"
    const val CHANNEL_REVIEW = "evening_review"
    const val CHANNEL_DIAMONDS = "diamonds"
    const val CHANNEL_NUDGES = "buddy_nudges"

    /** Buddy's nudge replaces the last one: always this id. */
    const val ID_NUDGE = 3000

    /** Notification ids of the diamond messages (an earned diamond, a saved day). */
    const val ID_DIAMOND_EARNED = 500
    const val ID_DIAMOND_USED = 501
    const val CHANNEL_CELEBRATIONS = "celebrations"
    const val ID_MILESTONE = 502

    /** The morning alarm silences and removes itself after this long. */
    private const val MORNING_TIMEOUT_MS = 5 * 60 * 1000L

    /** Safe to call repeatedly. */
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)

        manager.deleteNotificationChannel(OLD_CHANNEL_MORNING)
        val morning = NotificationChannel(CHANNEL_MORNING, "Morning plan", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alarm that asks you to write today's plan and photograph it (the sound is played by the alarm itself)"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val checkIns = NotificationChannel(CHANNEL_CHECK_INS, "Check-ins", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Reminders to photograph your diary page"
            enableVibration(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val review = NotificationChannel(CHANNEL_REVIEW, "Evening review", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Nightly prompt to review your day"
        }
        val diamonds = NotificationChannel(CHANNEL_DIAMONDS, "Diamonds", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A new streak diamond, or a day that a diamond saved"
        }
        val nudges = NotificationChannel(CHANNEL_NUDGES, "Buddy's nudges", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Friendly nudges from Buddy during the day. Switch this channel off to silence only the nudges."
        }
        val celebrations = NotificationChannel(CHANNEL_CELEBRATIONS, "Celebrations", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Buddy cheers for streak milestones"
        }
        manager.createNotificationChannels(listOf(morning, checkIns, review, diamonds, nudges, celebrations))
    }

    /** True if the system will show notifications from this app (permission granted and not switched off). */
    fun canNotify(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Posts a check-in reminder. Returns false if notifications are off.
     *
     * For a real check-in ([checkInId] is not null) the notification has "Take photo" (opens the camera for
     * that slot) and "Skip" (a broadcast to [ActionReceiver]); tapping the body also opens the camera.
     * Posting again with the same [notificationId] replaces the old notification and alerts again, which is
     * what a snooze reminder is. [reminder] is 0 for the first reminder, 1..[maxReminders] for snoozes.
     */
    fun postCheckIn(
        context: Context,
        notificationId: Int,
        title: String,
        checkInId: Long?,
        reminder: Int,
        maxReminders: Int,
        test: Boolean,
        mood: BuddyMood? = null,
    ): Boolean {
        val text = when {
            test -> "This is a test alarm. If you see this, check-in reminders work."
            reminder > 0 -> "Reminder $reminder of $maxReminders: still waiting for your diary photo."
            else -> "Take a photo of your diary page showing today's progress."
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_CHECK_INS)
            .setSmallIcon(R.drawable.ic_stat_daytrack)
            .setContentTitle(if (test) "Test check-in" else title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
        buddyIcon(context, mood)?.let { builder.setLargeIcon(it) }

        if (checkInId == null) {
            builder.setContentIntent(openApp(context, notificationId))
        } else {
            // Buttons that open a screen use getActivity directly: Android blocks starting an activity from a receiver.
            val takePhoto = PendingIntent.getActivity(
                context,
                notificationId,
                MainActivity.cameraIntent(context, Routes.MODE_CHECKIN, checkInId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val skip = PendingIntent.getBroadcast(
                context,
                notificationId,
                Intent(context, ActionReceiver::class.java)
                    .setAction(ActionReceiver.ACTION_SKIP)
                    .putExtra(ActionReceiver.EXTRA_CHECK_IN_ID, checkInId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder
                .setContentIntent(takePhoto)
                .addAction(0, "Take photo", takePhoto)
                .addAction(0, "Skip", skip)
        }
        return notify(context, notificationId, builder.build())
    }

    /**
     * Posts the evening review prompt. Returns false if notifications are off.
     * A real review notification opens the Review screen for [date] and stays until the review is saved
     * (tapping it does not remove it); a test one only opens the app.
     */
    fun postReview(context: Context, notificationId: Int, date: LocalDate, test: Boolean, mood: BuddyMood? = null): Boolean {
        val title = if (test) "Test review" else "Evening review"
        val text = if (test) "This is a test alarm. If you see this, the review prompt works."
        else "How did today go? Rate it and note what went well."
        val builder = NotificationCompat.Builder(context, CHANNEL_REVIEW)
            .setSmallIcon(R.drawable.ic_stat_daytrack)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(test)
        buddyIcon(context, mood)?.let { builder.setLargeIcon(it) }
        builder.setContentIntent(
            if (test) openApp(context, notificationId)
            else PendingIntent.getActivity(
                context,
                notificationId,
                MainActivity.reviewIntent(context, date),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return notify(context, notificationId, builder.build())
    }

    /**
     * Builds the morning alarm: an alarm-category notification whose full-screen intent opens
     * [AlarmActivity] over the lock screen. The channel is silent: [MorningAlarmService] plays the sound.
     * It removes itself after 5 minutes; the next morning alarm is already set.
     * Tapping the notification opens the camera for the plan photo.
     */
    fun postMorning(context: Context, notificationId: Int, test: Boolean): Boolean =
        notify(context, notificationId, buildMorning(context, notificationId, test))

    /** The morning alarm notification: shown by [MorningAlarmService] while it rings, or posted alone as a fallback. */
    fun buildMorning(context: Context, notificationId: Int, test: Boolean): Notification {
        val title = if (test) "Test morning alarm" else "Write today's plan"
        val text = if (test) "This is a test alarm. If the screen lit up, full-screen alarms work."
        else "Write your schedule in the diary and photograph the page."
        val fullScreen = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, AlarmActivity::class.java)
                .putExtra(AlarmActivity.EXTRA_NOTIFICATION_ID, notificationId)
                .putExtra(AlarmActivity.EXTRA_TEST, test)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val tap = if (test) openApp(context, notificationId) else PendingIntent.getActivity(
            context,
            notificationId,
            MainActivity.cameraIntent(context, Routes.MODE_PLAN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ic_stat_daytrack)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setTimeoutAfter(MORNING_TIMEOUT_MS)
            .build()
    }

    /** Posts a diamond message ([earned] picks the id); tapping it opens the Diamonds screen. Returns false if notifications are off. */
    fun postDiamond(context: Context, earned: Boolean, title: String, text: String, mood: BuddyMood? = null): Boolean {
        val id = if (earned) ID_DIAMOND_EARNED else ID_DIAMOND_USED
        val open = PendingIntent.getActivity(
            context,
            id,
            MainActivity.diamondsIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_DIAMONDS)
            .setSmallIcon(R.drawable.ic_stat_daytrack)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(open)
            .apply { buddyIcon(context, mood)?.let { setLargeIcon(it) } }
            .build()
        return notify(context, id, notification)
    }

    /**
     * Posts Buddy's nudge (it replaces the last one). The large icon is Buddy's current face. [quote] follows the text when
     * given. Tapping opens the app; swiping it away is reported to [com.example.daytrack.nudge.NudgeReceiver] (for the back-off).
     */
    fun postNudge(context: Context, title: String, body: String, quote: String?, mood: BuddyMood): Boolean {
        val text = if (quote != null) "$body\n\u201C$quote" else body
        val dismissed = PendingIntent.getBroadcast(
            context,
            ID_NUDGE,
            Intent(context, com.example.daytrack.nudge.NudgeReceiver::class.java).setAction(com.example.daytrack.nudge.NudgeReceiver.ACTION_DISMISSED),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_NUDGES)
            .setSmallIcon(R.drawable.ic_stat_daytrack)
            .setContentTitle(title)
            .setContentText(if (quote != null) "$body \u201C${quote.substringBefore('\u201D')}\u201D" else body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, ID_NUDGE))
            .setDeleteIntent(dismissed)
            .apply { buddyIcon(context, mood)?.let { setLargeIcon(it) } }
            .build()
        return notify(context, ID_NUDGE, notification)
    }

    /** A streak milestone, with a proud Buddy. Tapping opens the app. */
    fun postMilestone(context: Context, title: String, text: String): Boolean {
        val notification = NotificationCompat.Builder(context, CHANNEL_CELEBRATIONS)
            .setSmallIcon(R.drawable.ic_stat_daytrack)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, ID_MILESTONE))
            .apply { buddyIcon(context, BuddyMood.PROUD)?.let { setLargeIcon(it) } }
            .build()
        return notify(context, ID_MILESTONE, notification)
    }

    /** Buddy's face for a notification's large icon, drawn from the same vector as the widget. */
    private fun buddyIcon(context: Context, mood: BuddyMood?): android.graphics.Bitmap? {
        if (mood == null) return null
        val drawable = androidx.core.content.ContextCompat.getDrawable(context, buddyDrawable(mood)) ?: return null
        return drawable.toBitmap(128, 128)
    }

    /** Removes a notification. For the morning alarm it also stops the sound and gives the alarm volume back. */
    fun cancel(context: Context, notificationId: Int) {
        if (notificationId == RequestCodes.MORNING || notificationId == RequestCodes.TEST_MORNING) {
            MorningAlarmService.stop(context)
        }
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    /** Removes the morning alarm notification and silences the alarm. */
    fun cancelMorning(context: Context) = cancel(context, RequestCodes.MORNING)

    private fun openApp(context: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @android.annotation.SuppressLint("MissingPermission") // areNotificationsEnabled() is checked first
    private fun notify(context: Context, id: Int, notification: android.app.Notification): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        manager.notify(id, notification)
        return true
    }
}

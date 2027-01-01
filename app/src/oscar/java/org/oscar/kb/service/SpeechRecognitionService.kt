package org.oscar.kb.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationManagerCompat.IMPORTANCE_NONE
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import helium314.keyboard.latin.R
import org.oscar.kb.speechRecognition.SpeechRecognition
import org.oscar.kb.speechRecognition.SpeechRecognition.Reason
import org.oscar.kb.speechRecognition.SpeechRecognition.Update
import org.oscar.kb.speechRecognition.TidySetting
import org.oscar.kb.speechRecognition.TidySpeech
import helium314.keyboard.latin.RichInputMethodManager
import org.oscar.kb.broadcastReceiver.DestroyServiceReceiver

/** Keeps the microphone allowed while the user is voice typing. Results go to the suggestion strip as local broadcasts. */
class SpeechRecognitionService : Service() {
    private var speechRecognition: SpeechRecognition? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_FINISH) {
            val current = speechRecognition
            if (current != null) current.finish() else stopSelf()
            return START_NOT_STICKY
        }
        startForegroundService()
        if (speechRecognition == null) {
            val locale = RichInputMethodManager.getInstance().currentSubtypeLocale
            speechRecognition = SpeechRecognition(this, locale, { update -> main.post { publish(update) } }).also { it.start() }
        }
        return START_NOT_STICKY
    }

    private fun publish(update: Update) {
        val result = Intent(ACTION_UPDATE)
        when (update) {
            is Update.Downloading -> result.putExtra(EXTRA_MESSAGE, getString(R.string.oscar_voice_downloading, update.percent)).putExtra(EXTRA_DOWNLOADING, true)
            is Update.Partial -> result.putExtra(EXTRA_MESSAGE, update.text)
            is Update.PackReady -> result.putExtra(EXTRA_MESSAGE, getString(R.string.oscar_voice_ready)).putExtra(EXTRA_ENDED, true)
            is Update.Done -> {
                // empty too when only "um" was said
                val text = if (TidySetting.isOn(this)) TidySpeech.tidy(update.text, update.language) else update.text
                if (text.isEmpty()) result.putExtra(EXTRA_MESSAGE, getString(R.string.oscar_voice_nothing_heard))
                else result.putExtra(EXTRA_TEXT, text)
                result.putExtra(EXTRA_ENDED, true)
            }
            is Update.Failed -> result.putExtra(EXTRA_ENDED, true).putExtra(EXTRA_MESSAGE, getString(when (update.reason) {
                Reason.DOWNLOAD -> R.string.oscar_voice_download_failed
                Reason.MICROPHONE -> R.string.oscar_voice_microphone_failed
                Reason.RECOGNITION -> R.string.oscar_voice_failed
            }))
        }
        if (result.getBooleanExtra(EXTRA_ENDED, false)) {
            // before the broadcast, so that tapping the mic again starts a new session
            speechRecognition = null
            stopSelf()
        }
        LocalBroadcastManager.getInstance(this).sendBroadcast(result)
    }

    private fun startForegroundService() {
        val notification = createNotification()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun createNotification(): Notification {
        registerNotificationChannel()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(NOTIFICATION_TITLE)
            .setStyle(createNotificationStyle())
            .setSmallIcon(R.drawable.oscar_main)
            .addAction(createActionForNotification())
            .build()
    }

    private fun registerNotificationChannel() {
        val notificationManager = NotificationManagerCompat.from(this)
        notificationManager.createNotificationChannel(createNotificationChannel())
    }

    private fun createNotificationChannel(): NotificationChannelCompat {
        return NotificationChannelCompat.Builder(CHANNEL_ID, IMPORTANCE_NONE)
            .setName(CHANNEL_NAME)
            .build()
    }

    private fun createNotificationStyle(): NotificationCompat.Style {
        return NotificationCompat.BigTextStyle()
            .bigText(NOTIFICATION_TEXT)
    }

    private fun createActionForNotification(): NotificationCompat.Action {
        val intent = Intent(this, DestroyServiceReceiver::class.java)
        val pendingIntent =
            PendingIntent.getBroadcast(this, 1, intent, PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Action(null, NOTIFICATION_ACTION_TITLE, pendingIntent)
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        speechRecognition?.cancel()
    }

    override fun onBind(p0: Intent?): IBinder? {
        return null
    }

    companion object {
        const val ACTION_FINISH = "org.oscar.kb.voice.FINISH"
        const val ACTION_UPDATE = "org.oscar.kb.voice.UPDATE"
        /** What to type. Only sent once, at the end. */
        const val EXTRA_TEXT = "text"
        /** What to show, never typed. */
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_DOWNLOADING = "downloading"
        const val EXTRA_ENDED = "ended"

        private const val CHANNEL_ID = "channel_id"
        private const val CHANNEL_NAME = "Background Work Notification"

        private const val NOTIFICATION_TITLE = "Voice control of the oscar is available to you."
        private const val NOTIFICATION_TEXT = ""
        private const val NOTIFICATION_ID = 1
        private const val NOTIFICATION_ACTION_TITLE = ""
    }
}

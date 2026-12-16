package com.example.daytrack.alarm

import android.app.KeyguardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.daytrack.MainActivity
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.ui.theme.DayTrackTheme

/**
 * The morning alarm screen. It is started by the full-screen intent of the morning notification and
 * shows over the lock screen. "Write plan & take photo" opens the camera in PLAN mode (asking you to unlock
 * the phone first); "Later" just closes it. Both remove the notification, which stops the sound.
 * The next morning alarm is already set.
 */
class AlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, RequestCodes.MORNING)
        val test = intent.getBooleanExtra(EXTRA_TEST, false)

        setContent {
            DayTrackTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (test) "Test morning alarm" else "Good morning",
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        Text(
                            "Write today's schedule in your diary, then photograph the page.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Button(onClick = { openCamera(notificationId) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Write plan & take photo")
                        }
                        OutlinedButton(onClick = { dismiss(notificationId) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Later")
                        }
                    }
                }
            }
        }
    }

    /** Stops the alarm, then opens the camera for the plan photo. On a locked phone the user unlocks first. */
    private fun openCamera(notificationId: Int) {
        Notifications.cancel(this, notificationId)
        val open = {
            startActivity(MainActivity.cameraIntent(this, Routes.MODE_PLAN))
            finish()
        }
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = open()
                override fun onDismissCancelled() = finish()
                override fun onDismissError() = open()
            },
        )
    }

    /** Removes the notification (which stops its sound) and closes the screen. */
    private fun dismiss(notificationId: Int) {
        Notifications.cancel(this, notificationId)
        finish()
    }

    companion object {
        const val EXTRA_NOTIFICATION_ID = "notificationId"
        const val EXTRA_TEST = "test"
    }
}

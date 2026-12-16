package com.example.daytrack.lock

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.time.Instant

/** What the main window shows: nothing yet, the lock screen, or the app. */
enum class Gate { CHECKING, LOCKED, OPEN }

/** The lock's memory while the app process lives: unlocked since start, and when the app last went to the background. */
class AppLockState {
    @Volatile var unlocked: Boolean = false
    @Volatile var backgroundedAt: Instant? = null
}

private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** True when the phone can check a fingerprint, face or PIN/pattern/password. False means no screen lock is set up. */
fun canAuthenticate(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

/**
 * Shows the system prompt: fingerprint, face (if the phone allows it for apps) or the phone's PIN, pattern or password.
 * [onSuccess] runs once the user is verified; cancelling or failing just leaves the lock screen up.
 */
fun promptUnlock(activity: FragmentActivity, onSuccess: () -> Unit) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock DayTrack")
        .setAllowedAuthenticators(AUTHENTICATORS)
        .build()
    prompt.authenticate(info)
}

/** Shown instead of the app while it is locked. It shows none of the diary. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("DayTrack is locked", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text("Use your fingerprint or phone PIN to open it.", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}

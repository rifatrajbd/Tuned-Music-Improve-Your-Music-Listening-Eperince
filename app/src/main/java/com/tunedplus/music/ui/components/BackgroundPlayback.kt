package com.tunedplus.music.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Many phones (Xiaomi, Realme, Oppo, Vivo, Samsung…) kill an app's music when it is cleared from
 * the recent apps, unless the app is exempt from battery optimization. Stock Android doesn't.
 * This asks Android, once, to let Tuned keep playing.
 */
object BackgroundPlayback {
    private const val PREFS = "background_playback"
    private const val KEY_ASKED = "asked"

    fun isAllowed(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)

    /** Android's "Let app always run in background?" prompt, or the battery list as a fallback. */
    @SuppressLint("BatteryLife")
    fun request(context: Context) {
        val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        for (intent in listOf(ask, list, details)) {
            if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    fun asked(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)

    fun markAsked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED, true).apply()
    }
}

/** Whether Tuned may run in the background, re-read whenever the screen comes back. */
@Composable
fun rememberBackgroundAllowed(): Boolean {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(BackgroundPlayback.isAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = BackgroundPlayback.isAllowed(context)
        onPauseOrDispose { }
    }
    return allowed
}

/** Shown once, the first time music plays, if Tuned isn't allowed to keep playing yet. */
@Composable
fun BackgroundPlaybackPrompt(isPlaying: Boolean) {
    val context = LocalContext.current
    val allowed = rememberBackgroundAllowed()
    var asked by remember { mutableStateOf(BackgroundPlayback.asked(context)) }
    if (!isPlaying || allowed || asked) return

    fun close() { BackgroundPlayback.markAsked(context); asked = true }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("Keep the music playing") },
        text = {
            Text(
                "Some phones stop the music when you clear Tuned from your recent apps. " +
                    "Allow Tuned to run in the background so your songs keep playing."
            )
        },
        confirmButton = {
            Button(onClick = { close(); BackgroundPlayback.request(context) }) { Text("Allow") }
        },
        dismissButton = { TextButton(onClick = ::close) { Text("Not now") } },
    )
}

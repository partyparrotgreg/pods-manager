package dev.greg.pods.service

import android.app.Activity
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent

/**
 * Opens the user's default digital assistant (Google, Claude, ...) for a stem long press.
 *
 * 1. `ACTION_ASSIST` on the assistant's package. With Claude this opens an empty new chat, so
 *    [VoiceModeTapService] (when the owner has turned it on) then presses Claude's Voice Mode button.
 * 2. Fallback: a fake headset-button long press. Android routes it to Google's voice search, which sends you
 *    to the assistant settings when another app is the default.
 *
 * Tried and dropped (2026-12-12): `Activity.showAssist()` from an invisible activity. The system accepts it,
 * but Claude answers an app's request with the same empty chat; only the system gesture gets its voice overlay.
 */
internal object AssistantLauncher {

    /**
     * Entry point for a stem long press. Claude's chat cannot show over the lock screen, so a locked or
     * sleeping phone is first woken and asked to unlock ([UnlockForAssistantActivity]).
     */
    fun open(context: Context) {
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val awake = context.getSystemService(PowerManager::class.java).isInteractive
        if (!locked && awake) return openNow(context)
        try {
            context.startActivity(
                Intent(context, UnlockForAssistantActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
            Log.i(LOG_TAG, "Stem long press: phone locked=$locked awake=$awake, asking for unlock first")
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Stem long press: could not ask for unlock", e)
            openNow(context)
        }
    }

    fun openNow(context: Context) {
        val assistant = defaultAssistantPackage(context)
        // Armed before Claude opens, so the button is pressed the moment it shows.
        if (assistant == VoiceModeTapService.CLAUDE_PACKAGE && !VoiceModeTapService.arm()) {
            Log.i(LOG_TAG, "Stem long press: voice mode tap is off, Claude opens a chat only")
        }
        if (!openAssistActivity(context, assistant)) pressHeadsetHook(context)
    }

    /** Starts the default assistant with ACTION_ASSIST. Returns false if nothing could be started. */
    private fun openAssistActivity(context: Context, assistant: String?): Boolean {
        val intent = Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        assistant?.let { intent.setPackage(it) }
        if (intent.resolveActivity(context.packageManager) == null) {
            Log.w(LOG_TAG, "Stem long press: no ACTION_ASSIST handler for ${intent.`package`}")
            return false
        }
        return try {
            // Starting an activity from a service needs the overlay permission (granted for the popup).
            context.startActivity(intent)
            Log.i(LOG_TAG, "Stem long press: ACTION_ASSIST -> ${intent.`package` ?: "system choice"}")
            true
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Stem long press: ACTION_ASSIST failed", e)
            false
        }
    }

    /**
     * Package of the default assistant, from the `assistant` secure setting (a flattened component name).
     * Not a public key, so it may be unreadable on some builds; then the system picks the handler.
     */
    private fun defaultAssistantPackage(context: Context): String? = try {
        Settings.Secure.getString(context.contentResolver, "assistant")
            ?.let(ComponentName::unflattenFromString)?.packageName
    } catch (e: SecurityException) {
        null
    }

    /** Oldest path: a headset-button long press, which the system routes to Google's voice search. */
    private fun pressHeadsetHook(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val now = SystemClock.uptimeMillis()
        fun key(action: Int, repeat: Int, flags: Int) =
            KeyEvent(now, now, action, KeyEvent.KEYCODE_HEADSETHOOK, repeat, 0, 0, 0, flags)
        audio.dispatchMediaKeyEvent(key(KeyEvent.ACTION_DOWN, 0, 0))
        audio.dispatchMediaKeyEvent(key(KeyEvent.ACTION_DOWN, 1, KeyEvent.FLAG_LONG_PRESS))
        audio.dispatchMediaKeyEvent(key(KeyEvent.ACTION_UP, 0, 0))
        Log.i(LOG_TAG, "Stem long press: headset key sent")
    }
}

/**
 * Invisible screen for a stem long press on a locked or sleeping phone: turns the display on, asks the system
 * to unlock (face, fingerprint or PIN), and opens the assistant once that succeeds. Nothing opens if the
 * unlock is cancelled; the lock screen is never bypassed.
 */
class UnlockForAssistantActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var attempts = 0
    private var requestedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // Not at once: while the display wakes, the lock screen changes scene and closes the unlock prompt,
        // which cancels the request (seen 2026-12-12, 0.15 s after asking).
        handler.postDelayed(::requestUnlock, SETTLE_MS)
    }

    private fun requestUnlock() {
        attempts++
        requestedAt = SystemClock.uptimeMillis()
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    Log.i(LOG_TAG, "Stem long press: unlocked")
                    AssistantLauncher.openNow(applicationContext)
                    finish()
                }

                override fun onDismissCancelled() {
                    val quick = SystemClock.uptimeMillis() - requestedAt < QUICK_CANCEL_MS
                    if (quick && attempts < MAX_ATTEMPTS && !isFinishing) {
                        // Too fast to be the owner: the lock screen closed its own prompt. Ask again.
                        Log.i(LOG_TAG, "Stem long press: unlock prompt closed by the system, asking again")
                        handler.postDelayed(::requestUnlock, SETTLE_MS)
                    } else {
                        Log.i(LOG_TAG, "Stem long press: unlock cancelled, assistant not opened")
                        finish()
                    }
                }

                override fun onDismissError() {
                    // Also reported when there was nothing to unlock (screen off, no lock showing).
                    Log.i(LOG_TAG, "Stem long press: no unlock needed")
                    AssistantLauncher.openNow(applicationContext)
                    finish()
                }
            },
        )
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        const val SETTLE_MS = 500L
        const val QUICK_CANCEL_MS = 1_000L
        const val MAX_ATTEMPTS = 3
    }
}

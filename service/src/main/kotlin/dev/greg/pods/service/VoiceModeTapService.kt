package dev.greg.pods.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Presses Claude's "Voice Mode" button after a stem long press has opened Claude.
 *
 * Why this exists: Claude shows its voice overlay only for the system's own assistant gesture (power button).
 * Every request an app can make (ACTION_ASSIST, VOICE_ASSIST, Activity.showAssist) opens an empty chat instead
 * (tried on a Pixel 8a, Android 17, Claude 1.261207.19 and 1.261210.19, 2026-12-12). The empty chat has a
 * Voice Mode button, so we press it.
 *
 * The service is off until the owner turns it on in the accessibility settings. It only receives events from
 * the Claude app (see `voice_mode_tap_service.xml`) and only acts while [arm]ed, for a few seconds.
 */
class VoiceModeTapService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastSeen = "nothing yet"
    private val poll = object : Runnable {
        override fun run() {
            if (!armed()) {
                if (deadline != 0L) {
                    deadline = 0L
                    Log.w(LOG_TAG, "Voice mode tap: no \"$VOICE_MODE_LABEL\" button found, gave up (front window: $lastSeen)")
                }
                return
            }
            if (!tryTap()) handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onServiceConnected() {
        instance = this
        Log.i(LOG_TAG, "Voice mode tap: service on")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacks(poll)
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (armed()) tryTap()
    }

    override fun onInterrupt() = Unit

    private fun startLooking() {
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    /** Presses Voice Mode if Claude shows it. Returns true once pressed. */
    private fun tryTap(): Boolean {
        val root = rootInActiveWindow
        lastSeen = root?.packageName?.toString() ?: "no window"
        if (root == null || lastSeen != CLAUDE_PACKAGE) return false
        val voice = findButton(root, VOICE_MODE_LABEL)
        if (voice != null) {
            deadline = 0L
            val pressed = voice.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            Log.i(LOG_TAG, "Voice mode tap: pressed \"$VOICE_MODE_LABEL\" in Claude, accepted=$pressed")
            return true
        }
        // No voice button: Claude is on another screen, such as "Chat not found". Its top bar has a
        // New chat button; press that once, after giving the normal screen time to draw.
        val now = SystemClock.uptimeMillis()
        if (!newChatPressed && now - armedAt > NEW_CHAT_AFTER_MS) {
            findButton(root, NEW_CHAT_LABEL)?.let { newChat ->
                newChatPressed = true
                deadline = now + ARMED_MS
                val pressed = newChat.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(LOG_TAG, "Voice mode tap: no voice button, pressed \"$NEW_CHAT_LABEL\" first, accepted=$pressed")
            }
        }
        return false
    }

    /**
     * Walks the node tree for a clickable node with this content description.
     * `findAccessibilityNodeInfosByText` is not used: it found nothing in Claude's Compose screen even with
     * the button showing (seen 2026-12-12).
     */
    private fun findButton(root: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var visited = 0
        while (queue.isNotEmpty() && visited++ < MAX_NODES) {
            val node = queue.removeFirst()
            if (node.contentDescription?.toString() == label && node.isClickable && node.isEnabled) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return null
    }

    companion object {
        /** Claude's Android package; the `assistant` secure setting on the owner's phone names it. */
        const val CLAUDE_PACKAGE = "com.anthropic.claude"

        /**
         * Content description of the voice button on Claude's new-chat screen. Source: a `uiautomator dump`
         * of Claude 1.261207.19 on 2026-12-12 (English). It will differ in other languages and may change.
         */
        private const val VOICE_MODE_LABEL = "Voice Mode"

        /**
         * Content description of the top-bar button on Claude's "Chat not found" screen. Source: a
         * `uiautomator dump` of Claude 1.261210.19 on 2026-12-12 (English).
         */
        private const val NEW_CHAT_LABEL = "New chat"

        private const val ARMED_MS = 6_000L
        private const val NEW_CHAT_AFTER_MS = 1_000L
        private const val POLL_MS = 250L
        private const val MAX_NODES = 2_000

        @Volatile private var instance: VoiceModeTapService? = null
        @Volatile private var deadline = 0L
        @Volatile private var armedAt = 0L
        @Volatile private var newChatPressed = false

        private fun armed() = SystemClock.uptimeMillis() < deadline

        /**
         * Asks the service to press Voice Mode as soon as Claude shows it. Returns false when the service is
         * not turned on; then nothing is pressed.
         */
        fun arm(): Boolean {
            val service = instance ?: return false
            armedAt = SystemClock.uptimeMillis()
            newChatPressed = false
            deadline = armedAt + ARMED_MS
            service.startLooking()
            return true
        }

        /** True when the owner has turned the service on in the accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, VoiceModeTapService::class.java)
            return Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')
                ?.any { ComponentName.unflattenFromString(it) == me } == true
        }
    }
}

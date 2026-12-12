package dev.greg.pods.surfaces

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Hosts one Compose tree in a TYPE_APPLICATION_OVERLAY window at the bottom of the screen.
 * A ComposeView outside an Activity has no lifecycle, so each window gets its own owner.
 */
class OverlayHost(private val context: Context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var shown: Pair<ComposeView, WindowOwner>? = null

    val isShown: Boolean get() = shown != null

    fun show(content: @Composable () -> Unit) {
        if (shown != null) return
        val owner = WindowOwner()
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent(content)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            // Draw behind the navigation bar; the content pads itself with the insets.
            fitInsetsTypes = 0
        }
        windowManager.addView(view, params)
        owner.registry.currentState = Lifecycle.State.RESUMED
        shown = view to owner
    }

    fun dismiss() {
        val (view, owner) = shown ?: return
        shown = null
        owner.registry.currentState = Lifecycle.State.DESTROYED
        windowManager.removeView(view)
    }

    private class WindowOwner : LifecycleOwner, SavedStateRegistryOwner {
        val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this).apply { performRestore(null) }
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    }
}

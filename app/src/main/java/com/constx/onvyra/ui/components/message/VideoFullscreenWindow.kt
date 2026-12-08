package com.constx.onvyra.ui.components.message

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.WeakHashMap

/** Follows the video frame and restores the chat's orientation on exit. */
@Composable
internal fun VideoFullscreenWindow(
    aspectRatio: Float?,
    onDismiss: () -> Unit,
    content: @Composable (Window?) -> Unit,
) {
    val activity = LocalActivity.current
    val orientation = aspectRatio?.takeIf { it.isFinite() && it > 0f }?.let {
        when {
            it > 1f -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            it < 1f -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> null
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // A Dialog has its own window. Hiding only the Activity's bars leaves black system strips.
        val dialogView = LocalView.current
        val window = (dialogView.parent as? DialogWindowProvider)?.window
        if (activity != null) {
            LockFullscreenOrientation(activity, dialogView, orientation)
        }
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.let {
                WindowCompat.setDecorFitsSystemWindows(it, false)
                if (Build.VERSION.SDK_INT >= 28) it.attributes = it.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            content(window)
        }
    }
}

private class VideoOrientationRequest(val previous: Int, val applied: Int)

private val fullscreenOrientationRequests = WeakHashMap<Activity, VideoOrientationRequest>()

@Composable
private fun LockFullscreenOrientation(activity: Activity, dialogView: View, orientation: Int?) {
    // Keep the same orientation owner while late metadata or a different source changes the target.
    val lock = remember(activity, dialogView) { FullscreenOrientationLock(activity, dialogView) }
    DisposableEffect(lock) {
        dialogView.addOnAttachStateChangeListener(lock)
        onDispose { lock.dispose() }
    }
    SideEffect { lock.update(orientation) }
}

private class FullscreenOrientationLock(
    private val activity: Activity,
    private val dialogView: View,
) : View.OnAttachStateChangeListener {
    private var desired: Int? = null
    private var request: VideoOrientationRequest? = null

    private val applyOrientation = Runnable {
        val orientation = desired ?: return@Runnable
        if (!dialogView.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) return@Runnable
        val current = fullscreenOrientationRequests[activity]
        if (current === request && current?.applied == orientation) return@Runnable
        val previous = current?.previous ?: activity.requestedOrientation
        try {
            if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
            request = VideoOrientationRequest(previous, orientation)
                .also { fullscreenOrientationRequests[activity] = it }
        } catch (_: IllegalStateException) {
            // The activity can still play fullscreen if the system refuses orientation locking.
        }
    }

    fun update(orientation: Int?) {
        if (desired == orientation) return
        desired = orientation
        dialogView.removeCallbacks(applyOrientation)
        if (dialogView.isAttachedToWindow && orientation != null) dialogView.post(applyOrientation)
    }

    override fun onViewAttachedToWindow(view: View) {
        // Orientation can relayout both windows. Post after the dialog is attached and laid out.
        if (desired != null) view.post(applyOrientation)
    }

    override fun onViewDetachedFromWindow(view: View) {
        view.removeCallbacks(applyOrientation)
    }

    fun dispose() {
        dialogView.removeOnAttachStateChangeListener(this)
        dialogView.removeCallbacks(applyOrientation)
        val appliedRequest = request ?: return
        Handler(Looper.getMainLooper()).post {
            // A newer fullscreen session may already have taken over the activity.
            if (fullscreenOrientationRequests[activity] !== appliedRequest) return@post
            fullscreenOrientationRequests.remove(activity)
            if (activity.isFinishing || activity.isDestroyed ||
                activity.requestedOrientation != appliedRequest.applied || appliedRequest.applied == appliedRequest.previous
            ) return@post
            try {
                activity.requestedOrientation = appliedRequest.previous
            } catch (_: IllegalStateException) {
                // The activity may no longer accept orientation changes during dismissal.
            }
        }
    }
}

package ua.olex.family

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.view.animation.PathInterpolator
import android.window.SplashScreenView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant

/** How far the app has come up after the splash (0 hidden, 1 shown). Read in the draw phase by [Modifier.splashReveal]. */
class RevealState(start: Float = 0f) {
    var value by mutableFloatStateOf(start)
}

/** Fades the page up from 16 dp below as the splash leaves. */
fun Modifier.splashReveal(state: RevealState): Modifier = graphicsLayer {
    val t = state.value
    alpha = t
    translationY = (1f - t) * 16.dp.toPx()
}

/**
 * From the splash into the app, calmly, the same in every app of the family: Android shows the
 * launcher icon on its plate and plays its own gesture; then the icon settles to 92 % and the whole
 * splash (plate included) fades, both as ViewPropertyAnimators on the RenderThread so they keep the
 * screen's full rate while the main thread builds the page, and the page fades up under it from
 * 110 ms over 270 ms. Nothing flies across the screen and no plate lingers.
 *
 * Call [install] in onCreate before setContent with the [RevealState] that the root wraps with
 * [splashReveal]. Without the splash (a warm start) [RevealState] is simply set to 1.
 */
object SplashHandoff {
    fun install(activity: Activity, reveal: RevealState) {
        activity.splashScreen.setOnExitAnimationListener { splash ->
            if (!ValueAnimator.areAnimatorsEnabled()) { reveal.value = 1f; splash.remove(); return@setOnExitAnimationListener }
            val end = splash.iconAnimationStart?.plus(splash.iconAnimationDuration ?: Duration.ZERO)
            val wait = end?.let { (it.toEpochMilli() - Instant.now().toEpochMilli()).coerceIn(0, 800) } ?: 0
            splash.postDelayed({ handOver(splash, reveal) }, wait)
        }
    }

    private fun handOver(splash: SplashScreenView, reveal: RevealState) {
        val decelerate = PathInterpolator(0f, 0f, 0f, 1f)
        splash.iconView?.animate()?.scaleX(0.92f)?.scaleY(0.92f)?.alpha(0f)?.setDuration(130)?.setInterpolator(decelerate)?.start()
        splash.animate().alpha(0f).setDuration(160).setInterpolator(decelerate).withEndAction { splash.remove() }.start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 110; duration = 270; interpolator = decelerate
            addUpdateListener { reveal.value = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(animation: Animator) { reveal.value = 1f } })
            start()
        }
    }
}

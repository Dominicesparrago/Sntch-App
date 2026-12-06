package com.sntch.app.design

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Standard/enter/elastic curves from the final reference. */
val SntchStandardEase: Easing = CubicBezierEasing(.2f, 0f, 0f, 1f)
val SntchElasticEase: Easing = CubicBezierEasing(.34f, 1.3f, .64f, 1f)
val SntchEase: Easing = CubicBezierEasing(Sn.EaseX1, Sn.EaseY1, Sn.EaseX2, Sn.EaseY2)
val SntchExitEase: Easing = CubicBezierEasing(.4f, 0f, 1f, 1f)
val SntchEmphasizedEase: Easing = CubicBezierEasing(.2f, .8f, .2f, 1f)

/** True when the system "Remove animations" / animation scale 0 setting is on. */
val LocalReduceMotion = compositionLocalOf { false }

@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * List entrance: rise 14 dp and fade in over 460 ms, staggered 70 ms after 100 ms for the
 * first 8 items. Reduce-motion renders the final frame immediately.
 */
@Composable
fun RiseIn(index: Int = 0, content: @Composable () -> Unit) {
    val reduce = LocalReduceMotion.current
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }

    val delay = if (reduce) 0 else if (index < 8) 100 + index * 70 else 0
    val duration = if (reduce) 0 else 460

    val alpha by animateFloatAsState(
        targetValue = if (started || reduce) 1f else 0f,
        animationSpec = tween(duration, delayMillis = delay, easing = SntchEase),
        label = "rise-alpha",
    )
    val offsetY by animateDpAsState(
        targetValue = if (started || reduce) 0.dp else 14.dp,
        animationSpec = tween(duration, delayMillis = delay, easing = SntchEase),
        label = "rise-offset",
    )

    Box(Modifier.offset(y = offsetY).alpha(alpha)) { content() }
}

/** Count a statistic up from 0 over 800 ms. */
@Composable
fun rememberCountUp(target: Int): Float {
    val reduce = LocalReduceMotion.current
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target, reduce) {
        if (reduce) {
            anim.snapTo(target.toFloat())
        } else {
            anim.snapTo(0f)
            anim.animateTo(target.toFloat(), tween(800, easing = SntchEase))
        }
    }
    return anim.value
}

internal fun motionMillis(reduce: Boolean, normal: Int): Int = if (reduce) 0 else normal

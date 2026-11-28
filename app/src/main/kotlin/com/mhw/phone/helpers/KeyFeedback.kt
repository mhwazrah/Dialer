package com.mhw.phone.helpers

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import kotlin.math.abs

// Key-press feedback levels, for the dialpad vibration strength and tone volume
const val FEEDBACK_LOW = 0
const val FEEDBACK_MEDIUM = 1
const val FEEDBACK_HIGH = 2

private val FEEDBACK_LEVELS = listOf(FEEDBACK_LOW, FEEDBACK_MEDIUM, FEEDBACK_HIGH)

/**
 * Dialpad tone volume (ToneGenerator, 0..100) for a level; Medium keeps the earlier fixed 80. The framework maps this
 * value to 0.5 dB per step below 100, so the levels sit 10 dB apart: -20, -10 and 0 dB.
 */
internal fun toneVolumeFor(level: Int): Int = when (level) {
    FEEDBACK_LOW -> 60
    FEEDBACK_HIGH -> 100
    else -> 80
}

/** The level whose volume is nearest [volume]: a stored or imported value need not be one of the three. */
internal fun toneLevelOf(volume: Int): Int = FEEDBACK_LEVELS.minBy { abs(toneVolumeFor(it) - volume) }

/**
 * Android 10+ key-press effect for a level: the system's tuned tick, click and heavy click. Medium is the same click
 * the keys always played.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal fun keyEffect(level: Int): Int = when (level) {
    FEEDBACK_LOW -> VibrationEffect.EFFECT_TICK
    FEEDBACK_HIGH -> VibrationEffect.EFFECT_HEAVY_CLICK
    else -> VibrationEffect.EFFECT_CLICK
}

/**
 * Key-press vibration below Android 10 (no predefined effects): length (ms) and amplitude (1..255). Both change, so
 * the levels still differ on a vibrator without amplitude control, where only the length counts.
 */
internal fun keyVibration(level: Int): Pair<Long, Int> = when (level) {
    FEEDBACK_LOW -> 12L to 70
    FEEDBACK_HIGH -> 40L to 255
    else -> 22L to 160
}

/** The device vibrator, or null when there is none. */
fun Context.deviceVibrator(): Vibrator? {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        getSystemService(Vibrator::class.java)
    }
    return vibrator?.takeIf { it.hasVibrator() }
}

fun Vibrator.vibrateKeyPress(level: Int) {
    val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        VibrationEffect.createPredefined(keyEffect(level))
    } else {
        val (ms, amplitude) = keyVibration(level)
        VibrationEffect.createOneShot(ms, if (hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE)
    }
    vibrate(effect)
}

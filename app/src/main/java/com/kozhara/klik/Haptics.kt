package com.kozhara.klik

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Short, crisp key clicks. Pixel vibration motors support composition primitives,
 * which feel like a real key; other phones fall back to the predefined click.
 */
class Haptics(context: Context) {
    private val vibrator: Vibrator =
        context.getSystemService(VibratorManager::class.java).defaultVibrator

    private val effect: VibrationEffect =
        if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.7f)
                .compose()
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        }

    var enabled: Boolean = true

    fun tap() {
        if (enabled && vibrator.hasVibrator()) vibrator.vibrate(effect)
    }
}

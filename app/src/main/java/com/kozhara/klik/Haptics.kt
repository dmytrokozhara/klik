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

    /** Two quick clicks: "the mode changed". */
    private val double: VibrationEffect =
        if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 90)
                .compose()
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
        }

    var enabled: Boolean = true

    /** Always plays, even with key vibration off: it confirms a mode change. */
    fun double() {
        if (vibrator.hasVibrator()) vibrator.vibrate(double)
    }

    fun tap() {
        if (enabled && vibrator.hasVibrator()) vibrator.vibrate(effect)
    }
}

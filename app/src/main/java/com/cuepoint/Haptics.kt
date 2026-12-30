package com.cuepoint

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** What the ViewModel needs from the vibrator; tests fake it. C# analogue: IHaptics. */
interface Haptics {
    fun buzz(durationMs: Long)

    /** The loop fired: strong and unmistakable, unlike the 30 ms tap and the 150 ms disarm buzz. */
    fun threePulses()
}

class VibratorHaptics(context: Context) : Haptics {

    // VibratorManager is the modern API (API 31+), Vibrator is the legacy fallback
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    override fun buzz(durationMs: Long) =
        vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))

    override fun threePulses() =
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 120, 250, 120, 250), -1))
}

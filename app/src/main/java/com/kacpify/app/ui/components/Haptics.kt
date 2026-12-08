package com.kacpify.app.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.kacpify.app.data.local.HapticStrength
import com.kacpify.app.ui.theme.LocalKacpifySettings

/**
 * Tactile haptic engine synced with Kacpify 2.0's haptic strength preference, spring physics,
 * tab scrubbing, swipe detents, and like bursts.
 */
@Immutable
class KacpifyHaptics(
    private val view: View,
    private val strength: HapticStrength = HapticStrength.MEDIUM
) {
    fun tick() {
        if (strength == HapticStrength.OFF) return
        val flag = when {
            strength == HapticStrength.LIGHT -> HapticFeedbackConstants.CLOCK_TICK
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 -> HapticFeedbackConstants.TEXT_HANDLE_MOVE
            else -> HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(flag)
    }

    fun tap() {
        if (strength == HapticStrength.OFF) return
        val flag = when (strength) {
            HapticStrength.LIGHT -> HapticFeedbackConstants.CLOCK_TICK
            HapticStrength.CRISP -> HapticFeedbackConstants.KEYBOARD_TAP
            else -> HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(flag)
    }

    fun snap() {
        if (strength == HapticStrength.OFF) return
        val flag = when {
            strength == HapticStrength.LIGHT -> HapticFeedbackConstants.CONTEXT_CLICK
            strength == HapticStrength.CRISP -> HapticFeedbackConstants.LONG_PRESS
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> HapticFeedbackConstants.GESTURE_START
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(flag)
    }

    fun confirm() {
        if (strength == HapticStrength.OFF) return
        val flag = when {
            strength == HapticStrength.LIGHT -> HapticFeedbackConstants.CONTEXT_CLICK
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> HapticFeedbackConstants.CONFIRM
            else -> HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(flag)
    }

    fun pop() {
        if (strength == HapticStrength.OFF) return
        val flag = when {
            strength == HapticStrength.LIGHT -> HapticFeedbackConstants.CONTEXT_CLICK
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> HapticFeedbackConstants.TOGGLE_ON
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> HapticFeedbackConstants.CONFIRM
            else -> HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(flag)
    }
}

@Composable
fun rememberKacpifyHaptics(): KacpifyHaptics {
    val view = LocalView.current
    val strength = LocalKacpifySettings.current.hapticStrength
    return remember(view, strength) { KacpifyHaptics(view, strength) }
}

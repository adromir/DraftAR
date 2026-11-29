package com.example.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.StringRes
import com.example.R
import com.example.domain.DoorSwing
import com.example.domain.OpeningType
import com.example.domain.UnitSystem
import com.example.export.PdfScaleMode
import com.example.ui.ArToolMode

enum class ThemeMode(@StringRes val labelRes: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark)
}

/** Safely unwraps [ContextWrapper] chains to locate the host [Activity]. */
fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@StringRes
fun OpeningType.labelRes(): Int = when (this) {
    OpeningType.DOOR -> R.string.opening_door
    OpeningType.DOUBLE_DOOR -> R.string.opening_double_door
    OpeningType.SLIDING_DOOR -> R.string.opening_sliding_door
    OpeningType.WINDOW -> R.string.opening_window
    OpeningType.FLOOR_TO_CEILING_WINDOW -> R.string.opening_full_window
}

@StringRes
fun DoorSwing.labelRes(): Int = when (this) {
    DoorSwing.INWARD_LEFT -> R.string.swing_inward_left
    DoorSwing.INWARD_RIGHT -> R.string.swing_inward_right
    DoorSwing.OUTWARD_LEFT -> R.string.swing_outward_left
    DoorSwing.OUTWARD_RIGHT -> R.string.swing_outward_right
}

@StringRes
fun UnitSystem.labelRes(): Int = when (this) {
    UnitSystem.METRIC -> R.string.unit_metric
    UnitSystem.IMPERIAL -> R.string.unit_imperial
}

@StringRes
fun ArToolMode.labelRes(): Int = when (this) {
    ArToolMode.CORNER -> R.string.tool_corner
    ArToolMode.DOOR -> R.string.tool_door
    ArToolMode.WINDOW -> R.string.tool_window
}

fun PdfScaleMode.localizedLabel(context: Context): String = when (this) {
    PdfScaleMode.AUTO_STANDARD -> context.getString(R.string.pdf_scale_auto)
    else -> label
}

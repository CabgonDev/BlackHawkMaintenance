package com.cabgon.blackhawk.ui.inspection

import android.content.res.Resources
import java.text.NumberFormat

internal fun Resources.formatInspectionHours(hours: Float): String {
    val decimal = hours.toString().toBigDecimalOrNull()
    return NumberFormat.getNumberInstance(configuration.locales[0]).apply {
        isGroupingUsed = false
        minimumFractionDigits = 1
        maximumFractionDigits = 340
    }.format(decimal ?: hours)
}

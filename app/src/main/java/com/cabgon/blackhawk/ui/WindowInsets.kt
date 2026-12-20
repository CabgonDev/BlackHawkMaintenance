package com.cabgon.blackhawk.ui

import android.view.View
import android.view.ViewGroup
import android.app.Activity
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.WindowInsetsControllerCompat
import com.cabgon.blackhawk.R

@Suppress("DEPRECATION")
internal fun Activity.applyBrandSystemBars() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        val brandColor = ContextCompat.getColor(this, R.color.primary)
        window.statusBarColor = brandColor
        window.navigationBarColor = brandColor
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
    }
    WindowInsetsControllerCompat(window, window.decorView).apply {
        isAppearanceLightStatusBars = false
        isAppearanceLightNavigationBars = false
    }
}

internal fun View.applySafeAreaPadding(includeIme: Boolean = false) {
    val left = paddingLeft
    val top = paddingTop
    val right = paddingRight
    val bottom = paddingBottom
    val system = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    val types = if (includeIme) system or WindowInsetsCompat.Type.ime() else system

    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val safeArea = insets.getInsets(types)
        view.updatePadding(
            left = left + safeArea.left,
            top = top + safeArea.top,
            right = right + safeArea.right,
            bottom = bottom + safeArea.bottom
        )
        insets
    }
    doOnAttach { ViewCompat.requestApplyInsets(it) }
}

internal fun View.applySystemBarMargins(includeBottom: Boolean = true) {
    val initial = layoutParams as ViewGroup.MarginLayoutParams
    val left = initial.leftMargin
    val top = initial.topMargin
    val right = initial.rightMargin
    val bottom = initial.bottomMargin
    val types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val safeArea = insets.getInsetsIgnoringVisibility(types)
        view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            leftMargin = left + safeArea.left
            topMargin = top + safeArea.top
            rightMargin = right + safeArea.right
            bottomMargin = bottom + if (includeBottom) safeArea.bottom else 0
        }
        insets
    }
    doOnAttach { ViewCompat.requestApplyInsets(it) }
}

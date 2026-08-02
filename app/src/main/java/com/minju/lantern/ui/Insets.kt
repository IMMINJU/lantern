package com.minju.lantern.ui

import android.view.View
import android.view.WindowInsets

/**
 * Keeps content clear of the status and navigation bars.
 *
 * From targetSdk 35 Android draws apps edge to edge and no longer insets them, so a
 * screen has to make that room itself or its top row ends up under the status bar. The
 * padding already set in the layout is kept and the bar heights are added to it.
 */
fun View.padForSystemBars() {
    val basePaddingTop = paddingTop
    val basePaddingBottom = paddingBottom
    setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars())
        view.setPadding(
            view.paddingLeft,
            basePaddingTop + bars.top,
            view.paddingRight,
            basePaddingBottom + bars.bottom,
        )
        insets
    }
}

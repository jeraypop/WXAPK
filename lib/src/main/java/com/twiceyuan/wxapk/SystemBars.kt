package com.twiceyuan.wxapk

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

/**
 * 让系统栏图标的明暗跟随当前窗口背景。
 *
 * ### 为什么库要自己处理
 * 状态栏图标颜色由**宿主主题**的 `android:windowLightStatusBar` 决定。
 * 库被别的宿主引入时继承的是对方的主题，宿主没设这一项（很常见），
 * 就会出现「浅色页面 + 白色状态栏图标」——状态栏几乎看不见。
 *
 * 放在库里就要求自己不依赖宿主主题：读窗口背景色的亮度，亮底用深色图标、暗底用白色图标。
 * 用 `WindowCompat` 而不是 `WindowInsetsController` 直调，避免低版本 API 问题。
 */
internal fun Activity.applySystemBarIconAppearance() {
    val lightBackground = isWindowBackgroundLight()
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.isAppearanceLightStatusBars = lightBackground
    controller.isAppearanceLightNavigationBars = lightBackground
}

/**
 * 读当前主题的窗口背景并判断明暗。
 *
 * 优先 `windowBackground`（若它是纯色），拿不到纯色时退回 `colorBackground`；
 * 两者都透明（弹窗式主题）时按浅色处理 —— 这种情况宿主一般在后面还有别的界面。
 */
private fun Activity.isWindowBackgroundLight(): Boolean {
    val attrs = intArrayOf(android.R.attr.windowBackground, android.R.attr.colorBackground)
    val typedArray = obtainStyledAttributes(attrs)
    var color = Color.TRANSPARENT
    try {
        (typedArray.getDrawable(0) as? ColorDrawable)?.let { color = it.color }
        if (Color.alpha(color) == 0) {
            color = typedArray.getColor(1, Color.WHITE)
        }
    } finally {
        typedArray.recycle()
    }
    if (Color.alpha(color) == 0) return true
    return ColorUtils.calculateLuminance(color) > 0.5
}

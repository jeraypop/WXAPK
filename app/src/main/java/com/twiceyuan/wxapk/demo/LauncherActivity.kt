package com.twiceyuan.wxapk.demo

import android.app.Activity
import android.os.Bundle
import com.filetimerestore.fixer.ui.PhotoTimeFixerUi
import com.twiceyuan.wxapk.Wxapk

/**
 * 宿主入口：只做一件事 —— 把「照片时间修复」作为第二个功能交给库。
 *
 * 库会根据清单里有没有「所有文件访问」权限决定：
 *  - 有 → 先弹选择框，用户自己选去 apk.1 还是照片修复；
 *  - 没有 → 直接进 apk.1 主页，不弹框。
 *
 * 这里传的是 applicationContext：库会先打开自己的主页再弹框，
 * 所以本 Activity 可以立即 finish()，不会留下空白页。
 */
class LauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Wxapk.start(applicationContext, PhotoTimeFixerUi::start)
        finish()
    }
}

package com.twiceyuan.wxapk

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import android.view.View

/**
 * 宿主提供的「另一个功能」的启动方式。
 *
 * 用接口而不是直接依赖 FileTimeRestore：库不关心对面是什么模块，
 * 宿主只要给一个能把自己那个界面拉起来的入口即可，
 * 例如 `Wxapk.start(context, PhotoTimeFixerUi::start)`。
 */
fun interface PhotoEntry {
    fun start(context: Context)
}

/**
 * 本库的统一入口。
 *
 * ### 用法
 * ```kotlin
 * // 只有 apk.1 安装能力：直接进主页，不弹任何东西
 * Wxapk.start(context)
 *
 * // 宿主还带了别的功能（如照片时间修复）：先让用户选去哪个界面
 * Wxapk.start(context, PhotoTimeFixerUi::start)
 * ```
 *
 * 传了 [photoEntry] 时弹出选择框；用户选「安装 APK.1 文件」进本库主页，
 * 选另一个则回调宿主自己的入口。没传就直连主页 —— 不弹框、不多一次点击。
 *
 * 另外有一层保险：**清单里没有「所有文件访问」权限**时一律不弹框（见 [start]），
 * 因为依赖该权限的第二个功能跑不起来，弹出来只会把用户带进死路。
 */
object Wxapk {

    internal const val EXTRA_CHOOSE_ENTRY = "com.twiceyuan.wxapk.extra.CHOOSE_ENTRY"

    private const val PERMISSION_MANAGE_EXTERNAL_STORAGE =
        "android.permission.MANAGE_EXTERNAL_STORAGE"

    /**
     * 跨 Context 传不了 lambda：当调用方不是 Activity 时，先把入口暂存起来，
     * 由 [WxapkMainActivity] 起来后取走并弹框。同进程内有效；
     * 进程被杀导致丢失时退化为直接进主页，不会崩。
     */
    @Volatile
    private var pendingPhotoEntry: PhotoEntry? = null

    /**
     * @param context 任意 Context；传 Activity 时对话框直接盖在宿主当前页面上，
     *                否则会先打开本库主页再弹框。
     * @param photoEntry 宿主另一个功能的入口；为空则直接进入 apk.1 主页。
     */
    @JvmStatic
    @JvmOverloads
    fun start(context: Context, photoEntry: PhotoEntry? = null) {
        // 保险措施：宿主若从清单里移除了「所有文件访问」权限（MANAGE_EXTERNAL_STORAGE），
        // 依赖它的第二个功能不可能正常工作 —— 此时不管传没传入口，都不弹选择框，直连主页。
        // 避免出现「点了照片修复，进去却一直在申请权限」的死路。
        if (photoEntry == null || !hasAllFilesAccess(context)) {
            openMain(context, choose = false)
            return
        }
        if (context is Activity) {
            showChooser(context, photoEntry) { openMain(context, choose = false) }
        } else {
            pendingPhotoEntry = photoEntry
            openMain(context, choose = true)
        }
    }

    /** 只打开 apk.1 主页。 */
    @JvmStatic
    fun openMain(context: Context) = openMain(context, choose = false)

    private fun openMain(context: Context, choose: Boolean) {
        val intent = Intent(context, WxapkMainActivity::class.java)
        if (choose) intent.putExtra(EXTRA_CHOOSE_ENTRY, true)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** 取走并清空暂存的入口，避免下次进主页时莫名弹框。 */
    internal fun consumePendingPhotoEntry(): PhotoEntry? =
        pendingPhotoEntry.also { pendingPhotoEntry = null }

    /**
     * 合并后的清单里是否还声明了「所有文件访问」权限。
     *
     * 用字符串而不是 `Manifest.permission.MANAGE_EXTERNAL_STORAGE`：后者是 API 30 才有的常量，
     * 本库 minSdk 23，直接写常量字面量不会因低版本缺失而出问题。
     *
     * 注意这里查的是**清单声明**而不是运行时授权状态：宿主如果保留了这个权限但用户还没授予，
     * 第二个功能自己会去引导授权，不属于本方法的判断范围。
     */
    @Suppress("DEPRECATION")
    internal fun hasAllFilesAccess(context: Context): Boolean {
        val requested = runCatching {
            val flags = PackageManager.GET_PERMISSIONS
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, flags)
            }
            info.requestedPermissions
        }.getOrNull()
        return requested?.contains(PERMISSION_MANAGE_EXTERNAL_STORAGE) == true
    }

    /**
     * @param openInstaller 选「安装 APK.1 文件」时要做什么。
     *                      从宿主页调用时是打开本库主页；已经在主页时是空操作（关掉弹框即可）。
     */
    internal fun showChooser(activity: Activity, photoEntry: PhotoEntry, openInstaller: () -> Unit) {
        // 用自定义布局而不是 setItems：标题需要居中，两个选项各带一行副标题说明功能
        val view = LayoutInflater.from(activity)
            .inflate(R.layout.wxapk_dialog_choose_entry, null)

        val dialog = AlertDialog.Builder(activity)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        view.findViewById<View>(R.id.wxapk_choose_installer).setOnClickListener {
            dialog.dismiss()
            openInstaller()
        }
        view.findViewById<View>(R.id.wxapk_choose_photo).setOnClickListener {
            dialog.dismiss()
            photoEntry.start(activity)
        }

        dialog.show()
    }
}

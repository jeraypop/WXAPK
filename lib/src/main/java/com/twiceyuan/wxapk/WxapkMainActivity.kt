package com.twiceyuan.wxapk

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.TextView
import androidx.core.view.WindowCompat
import java.io.File

/**
 * 库自带的入口页：管理 apk.1 文件、清理安装缓存。
 *
 * ### 为什么放进库里
 * 原来在 app 模块的 demo 里，宿主想复用得自己抄一遍布局和逻辑。
 * 现在宿主只需在 manifest 里给这个 Activity 挂上 LAUNCHER intent-filter，
 * 或直接 `startActivity(Intent(context, WxapkMainActivity::class.java))`。
 *
 * 命名带 Wxapk 前缀，避免和宿主自己的 MainActivity 混淆。
 */
open class WxapkMainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须放在 super.onCreate 之前：宿主清单可以给本 Activity 指定主题（优先级高于库清单），
        // 实测有宿主指定成 Theme.DeviceDefault，页面会整片漆黑。这里以库的浅色主题兜底，
        // 宿主若想跟随自己的主题，把 wxapk_force_own_theme 覆盖成 false。
        if (resources.getBoolean(R.bool.wxapk_force_own_theme)) {
            setTheme(R.style.WxapkTheme)
        }
        super.onCreate(savedInstanceState)
        // EdgeToEdge 只在 core 1.17+ 存在，宿主可能用更低版本（NoSuchMethodError 属于 Error），
        // 拿不到就跳过，不影响功能。
        runCatching { WindowCompat.enableEdgeToEdge(window) }
        setContentView(R.layout.wxapk_activity_main)

        // 状态栏图标明暗自适应：宿主主题可能没有 windowLightStatusBar，
        // 那样会出现「白底 + 白色图标」，状态栏等于看不见。
        applySystemBarIconAppearance()

        setupRows()
        showPendingChooser()
    }

    /**
     * 调用方不是 Activity 时（没有界面可以承载对话框），入口会先暂存、再打开本页，
     * 到这里补弹选择框。已经在主页了，所以选「安装 APK.1 文件」只需关掉弹框。
     */
    private fun showPendingChooser() {
        if (intent?.getBooleanExtra(Wxapk.EXTRA_CHOOSE_ENTRY, false) != true) return
        val photoEntry = Wxapk.consumePendingPhotoEntry() ?: return
        Wxapk.showChooser(this, photoEntry) { /* 已在主页，无需跳转 */ }
    }

    override fun onResume() {
        super.onResume()
        refreshInstallCacheSize()
        // 系统深色模式或宿主主题可能在别处改过，回到本页再对齐一次
        applySystemBarIconAppearance()
    }

    private fun setupRows() {
        findViewById<View>(R.id.layout_file_browser).setOnClickListener {
            openFileBrowser()
        }

        // 长按 = 换目录：弹框确认，且只释放本库自己 take 过的目录授权
        findViewById<View>(R.id.layout_file_browser).setOnLongClickListener {
            showReselectDirDialog()
            true
        }

        findViewById<View>(R.id.layout_clear_install_cache).setOnClickListener {
            clearInstallCache()
            refreshInstallCacheSize()
            toast(R.string.wxapk_install_cache_cleared)
        }
    }

    private fun openFileBrowser() {
        startActivity(Intent(this, FileBrowserActivity::class.java))
    }

    /**
     * 长按「管理apk.1文件」弹出的换目录确认框。
     * 已经记住目录时给出具体是哪些，确认后才释放授权；没记住过就只做说明。
     */
    private fun showReselectDirDialog() {
        val remembered = WxapkDirs.remembered(this)
        val builder = AlertDialog.Builder(this).setTitle(R.string.wxapk_reselect_dir_title)

        if (remembered.isEmpty()) {
            builder
                .setMessage(R.string.wxapk_reselect_dir_message_empty)
                .setPositiveButton(R.string.wxapk_reselect_dir_open) { _, _ -> openFileBrowser() }
        } else {
            val labels = remembered.joinToString("、") { it.label }
            builder
                .setMessage(getString(R.string.wxapk_reselect_dir_message, labels))
                .setPositiveButton(R.string.wxapk_reselect_dir_confirm) { _, _ ->
                    WxapkDirs.forget(this)
                    openFileBrowser()
                }
                .setNegativeButton(android.R.string.cancel, null)
        }
        builder.show()
    }

    private fun refreshInstallCacheSize() {
        val cacheSize = getInstallCacheDir()?.size() ?: 0L
        val formattedSize = Formatter.formatFileSize(this, cacheSize)
        findViewById<TextView>(R.id.text_install_cache_size).text =
            getString(R.string.wxapk_install_cache_size, formattedSize)
    }

    private fun clearInstallCache() {
        getInstallCacheDir()?.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun getInstallCacheDir(): File? =
        getExternalFilesDir(InstallerActivity.TEMP_APK_PATH)

    private fun File.size(): Long {
        if (!exists()) return 0L
        if (isFile) return length()
        return listFiles()?.sumOf { it.size() } ?: 0L
    }
}

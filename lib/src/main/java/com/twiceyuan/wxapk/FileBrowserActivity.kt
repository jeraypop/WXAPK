package com.twiceyuan.wxapk

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile

/**
 * apk.1 文件列表。
 *
 * 把所有已记住的目录**合并到一个列表**里，按目录分组（组头是目录名），
 * 组内只列 apk.1 文件、按修改时间倒序 —— 刚收到的就在最上面。
 * 打开即见全部待安装文件，不用先选目录再逐层点进去。
 */
class FileBrowserActivity : Activity() {

    private companion object {
        const val REQUEST_CHOOSE_EXTERNAL = 1
        const val MENU_ADD_DIR = 3

        /** apk.1 及其多级后缀（apk.1.1 之类） */
        val APK_REGEX = Regex(".*\\.apk(\\.1){1,10}$")
    }

    /** 系统选择器的起始位置 */
    private val initialUri = DocumentsContract.buildTreeDocumentUri(
        /* authority = */ "com.android.externalstorage.documents",
        /* documentId = */ "primary:Download"
    )

    /** 列表行：目录分组头 / 文件 / 空目录提示 */
    private sealed interface Row {
        data class Header(val text: String) : Row
        data class Apk(val doc: DocumentFile) : Row
        data class Note(val text: String) : Row
    }

    private lateinit var adapter: ArrayAdapter<String>
    private val rows = mutableListOf<Row>()
    private val labels = mutableListOf<String>()

    /** onCreate 已经加载过一次，避免 onResume 紧接着重复扫描 */
    private var loaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // 放在 super.onCreate 之前：宿主清单给本 Activity 指定主题时（优先级高于库清单），
        // 页面会继承成宿主主题，实测有宿主指定 Theme.DeviceDefault 导致整片漆黑。
        if (resources.getBoolean(R.bool.wxapk_force_own_theme)) {
            setTheme(R.style.WxapkTheme)
        }
        super.onCreate(savedInstanceState)
        // WindowCompat.enableEdgeToEdge 是 androidx.core 1.17.0 才有的静态方法。
        // 本库打成 AAR 后不会传递依赖，宿主自己的 core 版本可能更低（实测 1.16.0），
        // 直接调用会抛 NoSuchMethodError（属于 Error 而非 Exception，普通 catch 拦不住），
        // 表现为「点文件管理直接闪退」。这里容错：拿不到就跳过边缘延伸，不影响功能。
        runCatching { WindowCompat.enableEdgeToEdge(window) }
        // 状态栏图标明暗自适应：不能依赖宿主主题有没有设 windowLightStatusBar
        applySystemBarIconAppearance()
        setupListView()
        actionBar?.setDisplayHomeAsUpEnabled(true)
        reload()
    }

    override fun onResume() {
        super.onResume()
        // 从安装流程回来后文件可能已被清理，重扫一遍
        if (loaded) reload()
        // 主题/深色模式可能在别的界面被改动，回来时再对齐一次
        applySystemBarIconAppearance()
    }

    // 有记住的目录时，标题栏右侧放一个「齿轮 + 添加目录」按钮。
    // 用 actionView 而不是普通菜单项：普通项会挤进「⋮」溢出菜单，两步点击且没有文字说明。
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (WxapkDirs.remembered(this).isNotEmpty()) {
            val item = menu.add(Menu.NONE, MENU_ADD_DIR, Menu.NONE, R.string.add_apk_dir)
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            val actionView = layoutInflater.inflate(R.layout.wxapk_action_add_dir, null)
            // 挂了 actionView 之后 MenuItem 自己的点击回调不会触发，必须绑在视图上
            actionView.setOnClickListener { pickNewDir() }
            item.actionView = actionView
        }
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                return true
            }

            MENU_ADD_DIR -> {
                pickNewDir()
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private fun setupListView() {
        val listView = ListView(this)
        listView.fitsSystemWindows = true
        // 列表为空（还没选目录）时如果背景透明，宿主遇到深色主题（如 Theme.DeviceDefault）
        // 会呈现整屏漆黑，容易被当成崩溃。这里跟随主题背景色，深浅色都正常。
        val tv = TypedValue()
        if (theme.resolveAttribute(android.R.attr.colorBackground, tv, true)) {
            listView.setBackgroundColor(tv.data)
        }
        setContentView(listView)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            val row = rows.getOrNull(position) ?: return@setOnItemClickListener
            if (row is Row.Apk) openInstallerActivity(row.doc)
        }
    }

    /** 扫描所有已记住的目录，重建合并列表。 */
    private fun reload() {
        val dirs = WxapkDirs.remembered(this)
        if (dirs.isEmpty()) {
            pickNewDir()
            return
        }

        rows.clear()
        labels.clear()

        dirs.forEach { dir ->
            val apks = apkFilesOf(dir.uri)
            rows += Row.Header(getString(R.string.wxapk_dir_header, dir.label, apks.size))
            if (apks.isEmpty()) {
                rows += Row.Note(getString(R.string.wxapk_dir_empty))
            } else {
                apks.forEach { rows += Row.Apk(it) }
            }
        }

        labels += rows.map { row ->
            when (row) {
                is Row.Header -> row.text
                is Row.Note -> row.text
                is Row.Apk -> getString(R.string.wxapk_apk_item, row.doc.name.orEmpty())
            }
        }

        adapter.notifyDataSetChanged()
        loaded = true
    }

    /** 某个目录下的 apk.1 文件，按修改时间倒序（最新的在最上面）。 */
    private fun apkFilesOf(treeUri: Uri): List<DocumentFile> {
        val tree = DocumentFile.fromTreeUri(this, treeUri) ?: return emptyList()
        return tree.listFiles()
            .filter { it.isFile && it.name?.let(APK_REGEX::matches) == true }
            .sortedByDescending { it.lastModified() }
    }

    private fun pickNewDir() {
        toast(R.string.prompt_choose_apk_dir)
        startActivityForResult(createChooseExternalIntent(initialUri), REQUEST_CHOOSE_EXTERNAL)
    }

    private fun createChooseExternalIntent(input: Uri?): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            if (input != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, input)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, intent: Intent?) {
        super.onActivityResult(requestCode, resultCode, intent)
        if (requestCode != REQUEST_CHOOSE_EXTERNAL) return

        val uri = intent?.data ?: return
        WxapkDirs.remember(this, uri)
        // 新目录的文件要并进同一个列表，菜单状态也可能变化
        invalidateOptionsMenu()
        reload()
    }

    // 分发 uri 到安装器页面
    private fun openInstallerActivity(selectedFile: DocumentFile) {
        val installIntent = Intent(this, InstallerActivity::class.java).apply {
            data = selectedFile.uri
        }
        startActivity(installIntent)
    }
}

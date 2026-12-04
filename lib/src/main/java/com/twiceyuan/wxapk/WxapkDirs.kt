package com.twiceyuan.wxapk

import android.content.Context
import android.content.Intent
import android.content.UriPermission
import android.net.Uri
import android.provider.DocumentsContract

/**
 * apk.1 所在目录的持久化授权管理。
 *
 * ### 设计要点
 * 1. 只处理本库自己记住的目录，不遍历释放宿主的其他 SAF 授权（作为 AAR 被依赖时不越权）。
 * 2. 可以同时记住**多个**目录（微信 WeiXin / WeChat、QQ 的 Download/QQ，以及用户自选的任意目录）。
 *    进入浏览页时：1 个直进、多个让用户选、0 个触发 SAF 选择。
 * 3. 「记住了哪些目录」记在自己的 SharedPreferences 里。系统授权只是凭证，不能靠它反推
 *    归属 —— 宿主可能也有同一个目录的授权。
 */
object WxapkDirs {

    private const val AUTHORITY_EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    private const val PREFS_NAME = "com.twiceyuan.wxapk.dirs"
    private const val KEY_DOC_IDS = "doc_ids"

    /**
     * 内置候选目录（documentId），顺序即进入时的建议优先级。
     * QQ 接收的 apk.1 默认落在 Download/QQ。
     */
    private val builtInCandidates: List<String> = listOf(
        "primary:Download/WeiXin",
        "primary:Download/WeChat",
        "primary:Download/QQ",
    )

    /** 一个已记住的目录。 */
    data class Dir(val uri: Uri, val label: String)

    /** 内置候选目录（tree uri）。 */
    @JvmStatic
    val candidateUris: List<Uri> = builtInCandidates.map(::treeUriOf)

    /**
     * 本库记住的、且系统授权仍然有效的目录。
     * 内置候选按 [builtInCandidates] 的顺序排在前面，用户自选的目录跟在后面。
     */
    @JvmStatic
    fun remembered(context: Context): List<Dir> {
        val docIds = rememberedDocIds(context)
        if (docIds.isEmpty()) return emptyList()

        val granted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri }
            .toSet()

        val ordered = builtInCandidates.filter { it in docIds } + docIds.filter { it !in builtInCandidates }
        return ordered.mapNotNull { docId ->
            val uri = treeUriOf(docId)
            if (uri !in granted) return@mapNotNull null
            Dir(uri, labelOf(docId))
        }
    }

    /** 记住用户选中的目录。可以记多个，互不覆盖。 */
    @JvmStatic
    fun remember(context: Context, uri: Uri) {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        saveDocIds(context, rememberedDocIds(context) + docId)
    }

    /** 清空本库记住的目录并释放对应授权，宿主其他持久化授权不受影响。 */
    @JvmStatic
    fun forget(context: Context) {
        val docIds = rememberedDocIds(context)
        if (docIds.isNotEmpty()) {
            val uris = docIds.map(::treeUriOf).toSet()
            context.contentResolver.persistedUriPermissions
                .filter { it.uri in uris }
                .forEach { release(context, it) }
        }
        saveDocIds(context, emptySet())
    }

    /**
     * 读记住的 documentId 集合。
     *
     * 第一次运行（没有记录）时，从系统已授权里把内置候选回收进来 —— 兼容旧版本只 take 了
     * 授权、没写记录的情况，避免升级后用户要重新选一遍目录。
     */
    private fun rememberedDocIds(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getStringSet(KEY_DOC_IDS, null)?.let { return it.toSet() }

        val granted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri }
            .toSet()
        val seeded = builtInCandidates.filter { treeUriOf(it) in granted }.toSet()
        saveDocIds(context, seeded)
        return seeded
    }

    private fun saveDocIds(context: Context, docIds: Set<String>) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_DOC_IDS, docIds)
            .apply()
    }

    private fun treeUriOf(documentId: String): Uri =
        DocumentsContract.buildTreeDocumentUri(AUTHORITY_EXTERNAL_STORAGE, documentId)

    /** `primary:Download/QQ` → `Download/QQ`，界面上够用，不必解析成中文路径。 */
    private fun labelOf(documentId: String): String = documentId.substringAfter(':')

    /**
     * 按记录里**实际持有**的权限位释放。
     *
     * 固定传 READ 会有问题：当初 take 过 READ|WRITE 时 WRITE 位会留下来，
     * 变成一条释放不掉的僵尸记录，表现为「清了但还在」。
     */
    private fun release(context: Context, permission: UriPermission) {
        var flags = 0
        if (permission.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (permission.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        if (flags == 0) return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(permission.uri, flags)
        }
    }
}

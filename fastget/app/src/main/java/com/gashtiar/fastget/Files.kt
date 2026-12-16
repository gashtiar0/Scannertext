package com.gashtiar.fastget

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Folders and files the user picks (Snaptube folder, WhatsApp statuses, anything). The site drives all of this. */
object Files {
    fun initialUri(path: String): Uri? = if (path.isBlank()) null else
        runCatching { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + path.trim('/')) }.getOrNull()

    fun persist(ctx: Context, u: Uri) = runCatching {
        ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }.recoverCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }

    fun trees(ctx: Context): JSONArray = JSONArray(ctx.contentResolver.persistedUriPermissions.filter { DocumentsContract.isTreeUri(it.uri) }.map { it.uri.toString() })

    /** Every file inside a picked folder (up to 4 levels deep), newest first. */
    fun list(ctx: Context, tree: String): JSONArray {
        val t = Uri.parse(tree); val out = ArrayList<JSONObject>()
        fun walk(docId: String, depth: Int) {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(t, docId)
            ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0); val name = c.getString(1) ?: ""; val mime = c.getString(2) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < 4) walk(id, depth + 1); continue }
                    if (name.startsWith(".nomedia")) continue
                    out += JSONObject().put("uri", DocumentsContract.buildDocumentUriUsingTree(t, id).toString()).put("name", name)
                        .put("mime", mime).put("size", c.getLong(3)).put("time", c.getLong(4))
                }
            }
        }
        runCatching { walk(DocumentsContract.getTreeDocumentId(t), 0) }
        return JSONArray(out.sortedByDescending { it.optLong("time") })
    }

    fun info(ctx: Context, u: Uri): JSONObject {
        val o = JSONObject().put("uri", u.toString()).put("mime", ctx.contentResolver.getType(u) ?: "")
        runCatching { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) { o.put("name", c.getString(0) ?: ""); o.put("size", c.getLong(1)) } } }
        return o
    }

    fun delete(ctx: Context, u: Uri): Boolean = runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, u) }.getOrDefault(false)

    /** Copy any file into Download/FastGet. */
    fun saveToDownloads(ctx: Context, u: Uri): Boolean = runCatching {
        val i = info(ctx, u); val name = i.optString("name").ifBlank { "file_${System.currentTimeMillis()}" }; val mime = i.optString("mime").ifBlank { "*/*" }
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FastGet")
            }
            val out = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            ctx.contentResolver.openOutputStream(out)!!.use { o -> ctx.contentResolver.openInputStream(u)!!.use { it.copyTo(o) } }
        } else {
            val f = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FastGet/$name"); f.parentFile?.mkdirs()
            f.outputStream().use { o -> ctx.contentResolver.openInputStream(u)!!.use { it.copyTo(o) } }
        }
        true
    }.getOrDefault(false)
}

package com.gashtiar.fastget

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/** Private, password-protected folder inside the app. Files here are invisible to the gallery and other apps. */
object Vault {
    val changed = mutableIntStateOf(0)
    private fun p(ctx: Context) = ctx.getSharedPreferences("vault", Context.MODE_PRIVATE)
    fun dir(ctx: Context) = File(ctx.filesDir, "vault").apply { mkdirs() }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun salt() = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun hasPin(ctx: Context) = p(ctx).contains("h")
    fun setPin(ctx: Context, pin: String) { val s = salt(); p(ctx).edit().putString("s", s).putString("h", sha(s + pin)).apply() }
    fun check(ctx: Context, pin: String) = p(ctx).getString("h", null) == sha((p(ctx).getString("s", "") ?: "") + pin)

    fun email(ctx: Context) = p(ctx).getString("mail", "") ?: ""
    fun setEmail(ctx: Context, m: String) = p(ctx).edit().putString("mail", m).apply()

    /** A one-time backup code shown once when the vault is created. */
    fun newRecovery(ctx: Context): String {
        val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; val r = SecureRandom()
        val code = (1..12).map { abc[r.nextInt(abc.length)] }.chunked(4).joinToString("-") { it.joinToString("") }
        val s = salt(); p(ctx).edit().putString("rs", s).putString("rh", sha(s + code)).apply()
        return code
    }
    fun checkRecovery(ctx: Context, code: String): Boolean {
        val c = code.uppercase().filter { it.isLetterOrDigit() }.chunked(4).joinToString("-")
        return p(ctx).getString("rh", null) == sha((p(ctx).getString("rs", "") ?: "") + c)
    }

    fun files(ctx: Context): List<File> = (dir(ctx).listFiles()?.toList() ?: emptyList()).sortedByDescending { it.lastModified() }
    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "com.gashtiar.fastget.files", f)
    fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"

    private fun nameOf(ctx: Context, u: Uri, fallback: String): String =
        runCatching { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }
            .getOrNull() ?: fallback

    /** Copy a file into the vault. The caller then deletes the public copy. */
    fun hide(ctx: Context, u: Uri, fallbackName: String) {
        var name = nameOf(ctx, u, fallbackName).replace('/', '_')
        var out = File(dir(ctx), name); var n = 1
        while (out.exists()) { out = File(dir(ctx), "${n++}_$name") }
        ctx.contentResolver.openInputStream(u)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
        changed.intValue++
    }

    /** Move a file back to Download/FastGet. */
    fun unhide(ctx: Context, f: File) {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name); put(MediaStore.Downloads.MIME_TYPE, mime(f))
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FastGet")
            }
            val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("نەکرا")
            ctx.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        } else {
            val out = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FastGet/${f.name}")
            out.parentFile?.mkdirs(); f.copyTo(out, true)
        }
        f.delete(); changed.intValue++
    }

    fun delete(f: File) { f.delete(); changed.intValue++ }

    fun quality(ctx: Context) = ctx.getSharedPreferences("dl", Context.MODE_PRIVATE).getString("quality", "ask") ?: "ask"
    fun setQuality(ctx: Context, q: String) { ctx.getSharedPreferences("dl", Context.MODE_PRIVATE).edit().putString("quality", q).apply(); changed.intValue++ }
}

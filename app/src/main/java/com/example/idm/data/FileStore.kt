package com.example.idm.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.example.idm.core.HeaderParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class Exported(val uri: String, val fileName: String)

@Singleton
class FileStore @Inject constructor(@ApplicationContext private val context: Context) {

    fun partFile(id: Long): File =
        File(context.getExternalFilesDir("parts") ?: File(context.filesDir, "parts"), "$id.part")

    fun usableSpace(): Long = partFile(0).parentFile?.apply { mkdirs() }?.usableSpace ?: 0

    fun mimeOf(name: String, fallback: String?): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: fallback ?: "application/octet-stream"

    suspend fun export(source: File, name: String, mime: String?, treeUri: String?): Exported =
        withContext(Dispatchers.IO) {
            val type = mimeOf(name, mime)
            val result = when {
                treeUri != null -> toTree(source, name, type, Uri.parse(treeUri))
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> toMediaStore(source, name, type)
                else -> toAppDownloads(source, name)
            }
            source.delete()
            result
        }

    private suspend fun toTree(source: File, name: String, mime: String, tree: Uri): Exported {
        val dir = DocumentFile.fromTreeUri(context, tree)?.takeIf { it.canWrite() }
            ?: throw IOException("Folder unduhan tidak bisa diakses. Pilih ulang di Pengaturan.")
        val unique = HeaderParser.uniqueName(name) { dir.findFile(it) != null }
        val target = dir.createFile(mime, unique) ?: throw IOException("Gagal membuat file di folder tujuan")
        try {
            val out = context.contentResolver.openOutputStream(target.uri) ?: throw IOException("Gagal menulis file")
            copy(source, out)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return Exported(target.uri.toString(), target.name ?: unique)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun toMediaStore(source: File, name: String, mime: String): Exported {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Gagal membuat file di folder Download")
        try {
            copy(source, resolver.openOutputStream(uri) ?: throw IOException("Gagal menulis file"))
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        // MediaStore mengganti nama sendiri bila sudah ada.
        val actual = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return Exported(uri.toString(), actual ?: name)
    }

    /** Android 8 dan 9 tanpa folder pilihan: folder Download milik aplikasi, tanpa izin storage. */
    private suspend fun toAppDownloads(source: File, name: String): Exported {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("Penyimpanan tidak tersedia")
        val target = File(dir, HeaderParser.uniqueName(name) { File(dir, it).exists() })
        try {
            copy(source, target.outputStream())
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        return Exported(uri.toString(), target.name)
    }

    private suspend fun copy(source: File, out: OutputStream) = withContext(Dispatchers.IO) {
        out.use { output ->
            source.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    fun delete(uriString: String) {
        val uri = Uri.parse(uriString)
        runCatching {
            when {
                uri.authority == "${context.packageName}.files" -> context.contentResolver.delete(uri, null, null)
                DocumentsContract.isDocumentUri(context, uri) ->
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                else -> context.contentResolver.delete(uri, null, null)
            }
        }
    }
}

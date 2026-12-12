package com.galleryshare.app.core.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.galleryshare.app.model.LocalStoredFile
import com.galleryshare.app.model.PendingUriItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

class LocalFileStore(private val context: Context) {
    private val internalReceivedDir: File
        get() = File(context.filesDir, "received").apply { mkdirs() }

    fun inspectUri(uri: Uri, relativeSubdir: String = ""): PendingUriItem {
        val resolver = context.contentResolver
        var name = "file_${System.currentTimeMillis()}"
        var size = 0L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        return PendingUriItem(
            uri = uri,
            filename = name,
            sizeBytes = size,
            mimeType = mime,
            relativeSubdir = relativeSubdir,
        )
    }

    fun collectFolderTree(treeUri: Uri): List<PendingUriItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val out = mutableListOf<PendingUriItem>()
        fun walk(dir: DocumentFile, rel: String) {
            for (child in dir.listFiles()) {
                val childName = child.name ?: continue
                if (child.isDirectory) {
                    val nextRel = if (rel.isBlank()) childName else "$rel/$childName"
                    walk(child, nextRel)
                } else if (child.isFile) {
                    out.add(
                        PendingUriItem(
                            uri = child.uri,
                            filename = childName,
                            sizeBytes = child.length(),
                            mimeType = child.type ?: "application/octet-stream",
                            relativeSubdir = rel,
                            lastModifiedMs = child.lastModified(),
                        )
                    )
                }
            }
        }
        walk(root, root.name ?: "")
        return out
    }

    suspend fun saveDownloadedStream(
        filename: String,
        treeUriString: String,
        stream: InputStream,
    ): LocalStoredFile = withContext(Dispatchers.IO) {
        val category = categorize(filename)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)

        val tempFile = File(context.cacheDir, "dl_${System.currentTimeMillis()}.tmp")
        var total = 0L
        tempFile.outputStream().use { out ->
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                out.write(buffer, 0, read)
                digest.update(buffer, 0, read)
                total += read
            }
        }
        val shaHex = digest.digest().joinToString("") { "%02x".format(it) }

        val treeUri = treeUriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        if (treeUri != null) {
            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            if (rootDoc != null && rootDoc.canWrite()) {
                val catDir = rootDoc.findFile(category)?.takeIf { it.isDirectory }
                    ?: rootDoc.createDirectory(category)
                    ?: rootDoc
                val destDoc = catDir.createFile("application/octet-stream", filename)
                if (destDoc != null) {
                    context.contentResolver.openOutputStream(destDoc.uri)?.use { out ->
                        tempFile.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    tempFile.delete()
                    return@withContext LocalStoredFile(
                        name = destDoc.name ?: filename,
                        category = category,
                        sizeBytes = total,
                        uri = destDoc.uri,
                        mimeType = destDoc.type ?: "application/octet-stream",
                        modifiedMs = System.currentTimeMillis(),
                        sha256 = shaHex,
                    )
                }
            }
        }

        val catDir = File(internalReceivedDir, category).apply { mkdirs() }
        val target = uniqueFile(catDir, filename)
        if (!tempFile.renameTo(target)) {
            tempFile.inputStream().use { inp -> target.outputStream().use { out -> inp.copyTo(out) } }
            tempFile.delete()
        }
        val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
        LocalStoredFile(
            name = target.name,
            category = category,
            sizeBytes = total,
            uri = contentUri,
            mimeType = guessMime(target.name),
            modifiedMs = target.lastModified(),
            sha256 = shaHex,
        )
    }

    fun listReceivedFiles(treeUriString: String): List<LocalStoredFile> {
        val out = mutableListOf<LocalStoredFile>()
        val treeUri = treeUriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        if (treeUri != null) {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root != null && root.exists()) {
                for (child in root.listFiles()) {
                    if (child.isDirectory) {
                        val cat = child.name ?: "Other"
                        for (file in child.listFiles()) {
                            if (file.isFile) {
                                out.add(
                                    LocalStoredFile(
                                        name = file.name ?: "file",
                                        category = cat,
                                        sizeBytes = file.length(),
                                        uri = file.uri,
                                        mimeType = file.type ?: "application/octet-stream",
                                        modifiedMs = file.lastModified(),
                                    )
                                )
                            }
                        }
                    } else if (child.isFile) {
                        val n = child.name ?: "file"
                        out.add(
                            LocalStoredFile(
                                name = n,
                                category = categorize(n),
                                sizeBytes = child.length(),
                                uri = child.uri,
                                mimeType = child.type ?: "application/octet-stream",
                                modifiedMs = child.lastModified(),
                            )
                        )
                    }
                }
            }
        }

        for (catDir in internalReceivedDir.listFiles().orEmpty()) {
            if (!catDir.isDirectory) continue
            for (file in catDir.listFiles().orEmpty()) {
                if (!file.isFile) continue
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                out.add(
                    LocalStoredFile(
                        name = file.name,
                        category = catDir.name,
                        sizeBytes = file.length(),
                        uri = uri,
                        mimeType = guessMime(file.name),
                        modifiedMs = file.lastModified(),
                    )
                )
            }
        }
        return out.sortedByDescending { it.modifiedMs }
    }

    fun buildOpenPreviewIntent(file: LocalStoredFile): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(file.uri, file.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun uniqueFile(dir: File, filename: String): File {
        var candidate = File(dir, filename)
        if (!candidate.exists()) return candidate
        val dot = filename.lastIndexOf('.')
        val stem = if (dot > 0) filename.substring(0, dot) else filename
        val ext = if (dot > 0) filename.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($i)$ext")
            i++
        }
        return candidate
    }

    companion object {
        fun categorize(filename: String): String {
            val ext = filename.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "pdf" -> "PDFs"
                "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "dng", "raw", "svg" -> "Images"
                "mp4", "mov", "mkv", "avi", "webm", "m4v" -> "Videos"
                "doc", "docx", "txt", "md", "csv", "xls", "xlsx", "ppt", "pptx" -> "Documents"
                "mp3", "wav", "m4a", "flac", "aac", "ogg" -> "Audio"
                "zip", "rar", "7z", "tar", "gz" -> "Archives"
                "apk" -> "Apps"
                else -> "Other"
            }
        }

        fun guessMime(filename: String): String {
            return when (filename.substringAfterLast('.', "").lowercase()) {
                "pdf" -> "application/pdf"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "mp4" -> "video/mp4"
                "zip" -> "application/zip"
                "txt" -> "text/plain"
                else -> "application/octet-stream"
            }
        }
    }
}

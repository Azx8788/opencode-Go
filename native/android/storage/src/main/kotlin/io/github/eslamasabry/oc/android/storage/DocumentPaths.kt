package io.github.eslamasabry.oc.android.storage

import android.content.Context
import android.database.MatrixCursor
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Document-id resolution and name rules for [InternalStorageProvider]; every path stays inside `filesDir`. */
internal object DocumentPaths {
    private val DOT_NAMES = setOf("", ".", "..")
    private val BAD_CHARS = Regex("[/\\u0000]")

    fun root(context: Context): File = context.filesDir.canonicalFile

    fun resolve(context: Context, documentId: String): File {
        val base = root(context)
        if (documentId == InternalStorageProvider.ROOT_ID) return base
        return insideRoot(base, walkLinks(base, idParts(documentId)).canonicalFile)
    }

    fun resolveOrNull(context: Context, documentId: String?): File? =
        if (documentId == null) {
            null
        } else {
            try {
                resolve(context, documentId)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

    fun safeName(context: Context, parent: File, name: String): String {
        val trimmed = name.trim()
        val staging = trimmed == InternalStorageProvider.BACKUP_STAGING && parent == root(context)
        if (trimmed in DOT_NAMES || staging || BAD_CHARS.containsMatchIn(trimmed)) {
            throw FileNotFoundException("Invalid name")
        }
        return trimmed
    }

    fun childIdOf(parentDocumentId: String, name: String): String =
        if (parentDocumentId == InternalStorageProvider.ROOT_ID) name else "$parentDocumentId/$name"

    fun parentIdOf(documentId: String): String {
        val cut = documentId.lastIndexOf('/')
        return if (cut <= 0) InternalStorageProvider.ROOT_ID else documentId.substring(0, cut)
    }

    private fun idParts(documentId: String): List<String> {
        val invalid =
            documentId.isEmpty() || documentId.startsWith("/") || documentId.contains('\u0000')
        if (invalid) throw FileNotFoundException("Invalid document id")
        val parts = documentId.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) {
            throw FileNotFoundException("Invalid document id")
        }
        return parts
    }

    private fun walkLinks(base: File, parts: List<String>): File {
        var walk = base
        for (part in parts) {
            walk = File(walk, part)
            if (DocumentFiles.isLink(walk)) throw FileNotFoundException("Symbolic link refused")
        }
        return walk
    }

    private fun insideRoot(base: File, file: File): File {
        val prefix = base.path + File.separator
        if (file.path != base.path && !file.path.startsWith(prefix)) {
            throw FileNotFoundException("Outside the app's files directory")
        }
        if (file.toPath().startsWith(File(base, InternalStorageProvider.BACKUP_STAGING).toPath())) {
            throw FileNotFoundException("Private backup workspace")
        }
        return file
    }
}

/** Symlink-safe file operations used by [InternalStorageProvider]. */
internal object DocumentFiles {
    fun isLink(file: File): Boolean =
        try {
            java.nio.file.Files.isSymbolicLink(file.toPath())
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }

    /** True when [child] is a real entry below the directory [parent], comparing canonical paths. */
    fun inside(parent: File, child: File): Boolean =
        parent.isDirectory && child.exists() && child.path.startsWith(parent.path + File.separator)

    fun deleteRecursively(file: File) {
        // A link is removed itself, never followed: deleting a rootfs link such as /bin must not wipe its target.
        if (isLink(file)) {
            if (!file.delete()) throw FileNotFoundException("Could not delete ${file.name}")
            return
        }
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        if (!file.delete()) throw FileNotFoundException("Could not delete ${file.name}")
    }
}

/** Cursor rows for [InternalStorageProvider]; requested columns keep their order and unknown ones are skipped. */
internal object DocumentRows {
    fun rootTitle(context: Context): String =
        context.applicationInfo.loadLabel(context.packageManager).toString()

    fun put(row: MatrixCursor.RowBuilder, requested: Set<String>, column: String, value: Any?) {
        if (column in requested) row.add(column, value)
    }

    fun includeFile(
        cursor: MatrixCursor,
        requested: Set<String>,
        documentId: String,
        file: File,
        context: Context,
    ) {
        val isDir = file.isDirectory
        val row = cursor.newRow()
        put(row, requested, Document.COLUMN_DOCUMENT_ID, documentId)
        put(
            row,
            requested,
            Document.COLUMN_DISPLAY_NAME,
            if (documentId == InternalStorageProvider.ROOT_ID) rootTitle(context) else file.name,
        )
        put(row, requested, Document.COLUMN_SIZE, if (isDir) 0L else file.length())
        put(
            row,
            requested,
            Document.COLUMN_MIME_TYPE,
            if (isDir) Document.MIME_TYPE_DIR else mimeTypeOf(file),
        )
        put(row, requested, Document.COLUMN_LAST_MODIFIED, file.lastModified())
        put(row, requested, Document.COLUMN_FLAGS, flagsFor(documentId, isDir))
    }

    private fun flagsFor(documentId: String, isDir: Boolean): Int =
        when {
            documentId == InternalStorageProvider.ROOT_ID -> Document.FLAG_DIR_SUPPORTS_CREATE
            isDir ->
                Document.FLAG_DIR_SUPPORTS_CREATE or
                    Document.FLAG_SUPPORTS_DELETE or
                    Document.FLAG_SUPPORTS_RENAME
            else ->
                Document.FLAG_SUPPORTS_WRITE or
                    Document.FLAG_SUPPORTS_DELETE or
                    Document.FLAG_SUPPORTS_RENAME
        }

    private fun mimeTypeOf(file: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"
}

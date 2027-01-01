package io.github.eslamasabry.oc.android.storage

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/**
 * Phase 3.4: the Storage Access Framework root behind the system file picker's "OpenCode Plus" entry.
 *
 * It exposes the app's private files directory (`filesDir`) as a browsable document tree with read/write access so a
 * file manager the person authorizes through the SAF picker can open, copy, rename, create and delete files under
 * `filesDir` (logs, the in-app Linux tree and the rest). The temporary backup workspace is reserved for the app.
 *
 * Every document id is a path relative to `filesDir`; [ROOT_ID] is `filesDir` itself. [DocumentPaths.resolve]
 * canonicalizes the id, rejects traversal/absolute paths, refuses any path component that is a symbolic link, and
 * checks the canonical target stays inside `filesDir`, so a crafted id cannot climb out of the app's private storage.
 *
 * The provider is registered with `android:permission="android.permission.MANAGE_DOCUMENTS"`: only the system documents
 * UI can query it directly; a file manager reaches it through the standard picker, which is the system asking the
 * person to grant access. Query cursors preserve the requested columns and their order.
 */
class InternalStorageProvider : DocumentsProvider() {

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val requested = cursor.columnNames.toSet()
        val row = cursor.newRow()
        DocumentRows.put(row, requested, Root.COLUMN_ROOT_ID, ROOT_ID)
        DocumentRows.put(row, requested, Root.COLUMN_DOCUMENT_ID, ROOT_ID)
        DocumentRows.put(row, requested, Root.COLUMN_TITLE, DocumentRows.rootTitle(ctx()))
        DocumentRows.put(row, requested, Root.COLUMN_SUMMARY, "The app's private files")
        // Directory pickers hide roots without parent/child checks. This flag must be paired with isChildDocument().
        DocumentRows.put(
            row,
            requested,
            Root.COLUMN_FLAGS,
            Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD,
        )
        DocumentRows.put(row, requested, Root.COLUMN_ICON, ctx().applicationInfo.icon)
        return cursor
    }

    override fun isChildDocument(parentDocumentId: String?, documentId: String?): Boolean {
        val parent = DocumentPaths.resolveOrNull(ctx(), parentDocumentId)
        val child = DocumentPaths.resolveOrNull(ctx(), documentId)
        return parent != null && child != null && DocumentFiles.inside(parent, child)
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val file = DocumentPaths.resolve(ctx(), documentId)
        DocumentRows.includeFile(cursor, cursor.columnNames.toSet(), documentId, file, ctx())
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val requested = cursor.columnNames.toSet()
        val parent = DocumentPaths.resolve(ctx(), parentDocumentId)
        val atRoot = parent == DocumentPaths.root(ctx())
        val children =
            parent.listFiles().orEmpty().filter { child ->
                !DocumentFiles.isLink(child) && !(atRoot && child.name == BACKUP_STAGING)
            }
        for (child in children) {
            val childId = DocumentPaths.childIdOf(parentDocumentId, child.name)
            DocumentRows.includeFile(cursor, requested, childId, child, ctx())
        }
        return cursor
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        val file = DocumentPaths.resolve(ctx(), documentId)
        if (file.isDirectory) throw FileNotFoundException("Not a file: $documentId")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String,
    ): String {
        val context = ctx()
        val parent = DocumentPaths.resolve(context, parentDocumentId)
        if (!parent.isDirectory) throw FileNotFoundException("Not a directory: $parentDocumentId")
        val target = File(parent, DocumentPaths.safeName(context, parent, displayName))
        val created =
            if (mimeType == Document.MIME_TYPE_DIR) {
                target.mkdir() || target.isDirectory
            } else {
                target.createNewFile() || target.isFile
            }
        if (!created) throw FileNotFoundException("Could not create ${target.name}")
        return DocumentPaths.childIdOf(parentDocumentId, target.name)
    }

    override fun deleteDocument(documentId: String) {
        val file = DocumentPaths.resolve(ctx(), documentId)
        if (file == DocumentPaths.root(ctx())) throw FileNotFoundException("Cannot delete the root")
        DocumentFiles.deleteRecursively(file)
        revokeDocumentPermission(documentId)
    }

    override fun renameDocument(documentId: String, displayName: String): String? {
        val context = ctx()
        val file = DocumentPaths.resolve(context, documentId)
        if (file == DocumentPaths.root(ctx())) throw FileNotFoundException("Cannot rename the root")
        val parent = requireNotNull(file.parentFile)
        val target = File(parent, DocumentPaths.safeName(context, parent, displayName))
        val blocked = (target.exists() && target != file) || !file.renameTo(target)
        if (blocked) throw FileNotFoundException("Could not rename $displayName")
        revokeDocumentPermission(documentId)
        return DocumentPaths.childIdOf(DocumentPaths.parentIdOf(documentId), target.name)
    }

    private fun ctx(): Context = requireNotNull(context)

    companion object {
        /** Mirrors BackupStaging in the backup workspace; the app's own temporary restore folder. */
        internal const val BACKUP_STAGING = ".oc-backup-staging"

        /** The document id of filesDir itself; [InternalStorageAccess] opens the picker at this root. */
        const val ROOT_ID = "root"

        private val DEFAULT_ROOT_PROJECTION =
            arrayOf(
                Root.COLUMN_ROOT_ID,
                Root.COLUMN_DOCUMENT_ID,
                Root.COLUMN_TITLE,
                Root.COLUMN_SUMMARY,
                Root.COLUMN_FLAGS,
                Root.COLUMN_ICON,
            )

        private val DEFAULT_DOCUMENT_PROJECTION =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_SIZE,
                Document.COLUMN_MIME_TYPE,
                Document.COLUMN_LAST_MODIFIED,
                Document.COLUMN_FLAGS,
            )
    }
}

/** The picker entry point for the provider: the system asks the person before granting any tree. */
object InternalStorageAccess {
    fun authority(context: Context): String = "${context.packageName}.internalstorage"

    fun rootUri(context: Context): Uri =
        DocumentsContract.buildRootUri(authority(context), InternalStorageProvider.ROOT_ID)

    fun openTreeIntent(context: Context): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, rootUri(context))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
}

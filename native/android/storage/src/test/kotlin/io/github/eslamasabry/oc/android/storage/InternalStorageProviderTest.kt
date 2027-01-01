package io.github.eslamasabry.oc.android.storage

import android.app.Application
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Phase 3.4 SAF DocumentsProvider: roots, documents, children, tree boundaries, symlinks, write operations. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InternalStorageProviderTest {
    private lateinit var app: Application
    private lateinit var provider: InternalStorageProvider

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        val info =
            ProviderInfo().apply {
                authority = InternalStorageAccess.authority(app)
                packageName = app.packageName
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
        provider = Robolectric.buildContentProvider(InternalStorageProvider::class.java).create(info).get()
    }

    fun Cursor.rows(): List<Map<String, Any?>> {
        val out = mutableListOf<Map<String, Any?>>()
        while (moveToNext()) {
            val row = mutableMapOf<String, Any?>()
            for (i in 0 until columnCount) row[getColumnName(i)] = getString(i)
            out += row
        }
        close()
        return out
    }

    private fun Cursor.values(column: String): List<String?> {
        val index = getColumnIndexOrThrow(column)
        val out = mutableListOf<String?>()
        while (moveToNext()) out += if (isNull(index)) null else getString(index)
        close()
        return out
    }

    @Test
    fun `B-SAF-301 queryRoots advertises isChild and create flags while preserving requested projection order`() {
        val cursor =
            provider.queryRoots(
                arrayOf(Root.COLUMN_FLAGS, Root.COLUMN_TITLE, Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID)
            )
        assertEquals(
            listOf(Root.COLUMN_FLAGS, Root.COLUMN_TITLE, Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID),
            (0 until cursor.columnCount).map { cursor.getColumnName(it) },
        )
        cursor.moveToFirst()
        assertEquals(
            InternalStorageProvider.ROOT_ID,
            cursor.getString(cursor.getColumnIndexOrThrow(Root.COLUMN_ROOT_ID)),
        )
        assertEquals(
            InternalStorageProvider.ROOT_ID,
            cursor.getString(cursor.getColumnIndexOrThrow(Root.COLUMN_DOCUMENT_ID)),
        )
        assertTrue(cursor.getString(cursor.getColumnIndexOrThrow(Root.COLUMN_TITLE)).isNotBlank())
        val flags = cursor.getInt(cursor.getColumnIndexOrThrow(Root.COLUMN_FLAGS))
        assertTrue(flags and Root.FLAG_SUPPORTS_IS_CHILD != 0)
        assertTrue(flags and Root.FLAG_SUPPORTS_CREATE != 0)
        assertTrue(flags and Root.FLAG_LOCAL_ONLY != 0)
        cursor.close()
    }

    @Test
    fun `B-SAF-302 documents and children resolve inside filesDir and hide backup staging`() {
        File(app.filesDir, "tree/notes.txt").apply {
            parentFile?.mkdirs()
            writeText("hello")
        }
        File(app.filesDir, ".oc-backup-staging").mkdirs()
        File(app.filesDir, ".oc-backup-staging/hidden.zip").writeText("zip")

        val projection = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
        val doc = provider.queryDocument("tree/notes.txt", projection)
        doc.moveToFirst()
        assertEquals("notes.txt", doc.getString(0))
        assertEquals("5", doc.getString(1))
        assertEquals("text/plain", doc.getString(2))
        doc.close()

        val children = provider.queryChildDocuments(InternalStorageProvider.ROOT_ID, null, null as String?)
        assertEquals(listOf("tree"), children.values(Document.COLUMN_DOCUMENT_ID))
        val nested = provider.queryChildDocuments("tree", null, null as String?)
        assertEquals(listOf("tree/notes.txt"), nested.values(Document.COLUMN_DOCUMENT_ID))
    }

    @Test
    fun `B-SAF-303 isChildDocument uses canonical boundaries and rejects siblings, traversal and symlinks`() {
        File(app.filesDir, "tree/a.txt").apply {
            parentFile?.mkdirs()
            writeText("a")
        }
        File(app.filesDir, "tree2/b.txt").apply {
            parentFile?.mkdirs()
            writeText("b")
        }
        val outside = File(app.cacheDir, "outside.txt").apply { writeText("secret") }
        val link = File(app.filesDir, "tree/link.txt")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        val linkDir = File(app.filesDir, "tree/escape")
        Files.createSymbolicLink(linkDir.toPath(), File(app.filesDir, "tree2").toPath())

        assertTrue(provider.isChildDocument(InternalStorageProvider.ROOT_ID, "tree"))
        assertTrue(provider.isChildDocument("tree", "tree/a.txt"))
        assertFalse(provider.isChildDocument("tree", "tree2/b.txt"), "a sibling prefix is not a child")
        assertFalse(provider.isChildDocument("tree", "tree/../tree2/b.txt"), "traversal is refused")
        assertFalse(provider.isChildDocument("tree", "tree/link.txt"), "a symlink to a file outside is refused")
        assertFalse(provider.isChildDocument("tree", "tree/escape/b.txt"), "a symlinked directory is refused")
        assertFalse(provider.isChildDocument(InternalStorageProvider.ROOT_ID, "../outside.txt"))

        assertFailsWith<FileNotFoundException> { provider.queryDocument("tree/link.txt", null) }
        assertFailsWith<FileNotFoundException> { provider.queryDocument("tree/../tree2/b.txt", null) }
        assertFailsWith<FileNotFoundException> { provider.openDocument("/etc/hosts", "r", null) }
        val listed = provider.queryChildDocuments("tree", null, null as String?).values(Document.COLUMN_DOCUMENT_ID)
        assertEquals(listOf("tree/a.txt"), listed, "symlinks are never listed")
    }

    @Test
    fun `B-SAF-304 create rename delete and open work within root`() {
        val id = provider.createDocument(InternalStorageProvider.ROOT_ID, "text/plain", "draft.txt")
        assertEquals("draft.txt", id)
        val file = File(app.filesDir, "draft.txt")
        assertTrue(file.isFile)

        val write = provider.openDocument(id, "w", null)
        ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write("hello".toByteArray()) }
        val read = provider.openDocument(id, "r", null)
        val text = ParcelFileDescriptor.AutoCloseInputStream(read).bufferedReader().use { it.readText() }
        assertEquals("hello", text)

        val renamed = provider.renameDocument(id, "final.txt")
        assertEquals("final.txt", renamed)
        assertTrue(File(app.filesDir, "final.txt").isFile)
        assertFalse(file.exists())

        provider.deleteDocument("final.txt")
        assertFalse(File(app.filesDir, "final.txt").exists())
        assertFailsWith<FileNotFoundException> {
            provider.createDocument(InternalStorageProvider.ROOT_ID, "text/plain", "..")
        }
        assertFailsWith<FileNotFoundException> {
            provider.createDocument(InternalStorageProvider.ROOT_ID, "text/plain", "a/b")
        }
        assertFailsWith<FileNotFoundException> {
            provider.createDocument(InternalStorageProvider.ROOT_ID, "text/plain", ".oc-backup-staging")
        }
        assertFailsWith<FileNotFoundException> { provider.deleteDocument(InternalStorageProvider.ROOT_ID) }
    }

    @Test
    fun `B-SAF-305 openTreeIntent targets this provider root`() {
        val intent = InternalStorageAccess.openTreeIntent(app)
        assertEquals("android.intent.action.OPEN_DOCUMENT_TREE", intent.action)
        val uri: Uri? = intent.getParcelableExtra("android.provider.extra.INITIAL_URI")
        assertNotNull(uri)
        assertEquals("content", uri.scheme)
        assertEquals(InternalStorageAccess.authority(app), uri.authority)
        assertEquals("root", uri.lastPathSegment?.substringAfterLast('/'))
        assertEquals("${app.packageName}.internalstorage", InternalStorageAccess.authority(app))
    }
}

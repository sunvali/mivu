package com.yakov103.mivu.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A folder from the system folder picker (Storage Access Framework). */
class DocumentFolder private constructor(context: Context, private val tree: Uri) : BackupFolder {
    private val resolver = context.contentResolver
    private val root = DocumentsContract.getTreeDocumentId(tree)

    private fun children(): Map<String, Uri> {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        return (resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), columns, null, null, null)
            ?: throw IOException("folder unavailable")).use { cursor ->
            buildMap { while (cursor.moveToNext()) cursor.getString(1)?.let { put(it, DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))) } }
        }
    }

    override fun read(name: String): InputStream? =
        children()[name]?.let { resolver.openInputStream(it) ?: throw IOException("copy unavailable") }

    override fun replace(name: String, fresh: String, file: File) {
        children()[name]?.let { children()[fresh]?.let(::remove) } // beside a complete copy, a leftover is redundant
        val leftover = children()[fresh]
        val written = create(if (leftover == null) fresh else name, file)
        if (leftover != null) return remove(leftover) // it may have been the only copy until now
        children()[name]?.let(::remove)
        // A provider that cannot rename gets a second full copy instead; one complete copy exists throughout.
        if (runCatching { DocumentsContract.renameDocument(resolver, written, name) }.isFailure || name !in children()) {
            create(name, file)
            remove(written)
        }
    }

    override fun delete(name: String) { children()[name]?.let(::remove) }

    private fun remove(document: Uri) {
        if (!DocumentsContract.deleteDocument(resolver, document)) throw IOException("copy not deleted")
    }

    private fun create(name: String, file: File): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, root)
        // The generic type keeps the name exactly as given; "application/json" may add a second extension.
        val document = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: throw IOException("copy not created")
        try {
            (resolver.openOutputStream(document, "w") ?: throw IOException("copy not writable")).use { out -> file.inputStream().use { it.copyTo(out) } }
            // Read back: a provider may report success for a short write, and "Saved" must mean the bytes are there.
            val same = resolver.openInputStream(document)?.buffered()?.use { written -> file.inputStream().buffered().use { sameBytes(it, written) } }
            if (same != true) throw IOException("copy incomplete")
            return document
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, document) }
            throw error
        }
    }

    private fun sameBytes(a: InputStream, b: InputStream): Boolean {
        while (true) {
            val byte = a.read()
            if (byte != b.read()) return false
            if (byte < 0) return true
        }
    }

    companion object {
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Keeps access to a folder just picked, across restarts. */
        fun keep(context: Context, tree: Uri) = context.contentResolver.takePersistableUriPermission(tree, ACCESS)

        /** The folder at [address], or null when it was deleted, its storage is gone or access was withdrawn. */
        fun open(context: Context, address: String): DocumentFolder? {
            val tree = Uri.parse(address)
            if (context.contentResolver.persistedUriPermissions.none { it.uri == tree && it.isReadPermission && it.isWritePermission }) return null
            return DocumentFolder(context.applicationContext, tree).takeIf { runCatching { it.children() }.isSuccess }
        }
    }
}

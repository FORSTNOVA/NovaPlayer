package com.novaplayer.app.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import android.webkit.MimeTypeMap
import java.io.FileNotFoundException
import java.io.IOException

/** Private, seekable content URIs shared by Media3, metadata retrieval and loudness analysis. */
class RootMediaProvider : ContentProvider() {
    private val handler by lazy {
        Handler(HandlerThread("RootMedia-read").apply { start() }.looper)
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Root 媒体仅支持读取")
        val ctx = requireNotNull(context)
        val storage = requireNotNull(ctx.getSystemService(StorageManager::class.java))
        try {
            val file = RootMedia.open(ctx, uri)
            return proxy(storage, handler, file)
        } catch (e: IOException) {
            throw FileNotFoundException("无法打开 ${uri.lastPathSegment} · ${e.message}").apply { initCause(e) }
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, COLUMN_LAST_MODIFIED)
        return RootMedia.open(requireNotNull(context), uri).use { file ->
            MatrixCursor(columns).apply {
                addRow(columns.map {
                    when (it) {
                        OpenableColumns.DISPLAY_NAME -> uri.lastPathSegment
                        OpenableColumns.SIZE -> file.size
                        COLUMN_LAST_MODIFIED -> file.modified
                        else -> throw IllegalArgumentException("未知媒体字段 $it")
                    }
                })
            }
        }
    }

    override fun getType(uri: Uri): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(requireNotNull(uri.lastPathSegment).substringAfterLast('.').lowercase())

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}

internal fun proxy(storage: StorageManager, handler: Handler, file: MediaReader): ParcelFileDescriptor {
    val callback = object : ProxyFileDescriptorCallback() {
        override fun onGetSize() = file.size
        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            try {
                return file.read(offset, size, data)
            } catch (e: IOException) {
                Log.e("RootMedia", "读取失败，偏移 $offset", e)
                throw ErrnoException("pread", OsConstants.EIO, e)
            }
        }
        override fun onRelease() {
            try {
                file.close()
            } catch (e: IOException) {
                Log.e("RootMedia", "关闭媒体失败", e)
            }
        }
    }
    var opened = false
    try {
        return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, callback, handler)
            .also { opened = true }
    } finally {
        if (!opened) file.close()
    }
}

package com.novaplayer.app.data

import android.content.Context
import android.net.Uri
import android.os.Process
import android.util.Log
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class RootItem(val name: String, val directory: Boolean, val size: Long, val modified: Long)

internal object RootMedia {
    const val AUTHORITY = "com.novaplayer.app.rootmedia"
    val external = Uri.parse("content://$AUTHORITY/external")
    val privateData = Uri.parse("content://$AUTHORITY/private")
    val shared = Uri.parse("content://$AUTHORITY/shared")

    fun isRoot(uri: Uri) = uri.authority?.substringAfterLast('@') == AUTHORITY

    fun label(uri: Uri): String {
        val base = when (uri.pathSegments.first()) {
            "external" -> "Android/data"
            "private" -> "应用私有数据"
            "shared" -> "内部存储"
            else -> throw IllegalArgumentException("未知的目录类型")
        }
        return (listOf(base) + uri.pathSegments.drop(1)).joinToString("/")
    }

    private fun path(uri: Uri, park: Boolean = false): String {
        val parts = uri.pathSegments
        require(uri.scheme == "content" && uri.authority == AUTHORITY &&
            uri.query == null && uri.fragment == null &&
            (parts.firstOrNull() in setOf("external", "private") || (park && parts.firstOrNull() == "shared")) &&
            parts.all { it != "." && it != ".." && '/' !in it && '\u0000' !in it })
        return parts.joinToString("/")
    }

    fun authorizedPath(uri: Uri, roots: List<String>): String {
        val file = path(uri)
        val parts = uri.pathSegments
        require(parts.size >= 3 && MediaTypes.video(parts.last()) != null) { "不是受支持的媒体" }
        val allowed = roots.any { root ->
            val dir = Uri.parse(root)
            isRoot(dir) && dir.pathSegments.size >= 2 && file.startsWith(path(dir) + "/")
        }
        if (!allowed) throw SecurityException("请重新添加该 Root 目录")
        return file
    }

    private val timer = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private var current: RootPipe? = null
    private val denied = MutableStateFlow<IOException?>(null)
    val authorizationFailure = denied.asStateFlow()
    private var expiry: ScheduledFuture<*>? = null

    // Start a fresh authorization attempt when browsing or refreshing a source.
    @Synchronized
    fun retryAuthorization() {
        denied.value = null
        if (current?.broken == true) current = null
    }

    private fun connection(context: Context): RootPipe {
        denied.value?.let { throw it }
        current?.let {
            if (it.broken) throw IOException("Root 连接中断，请重新扫描")
            return it
        }
        val apk = context.applicationInfo.sourceDir
        require('\'' !in apk)
        val user = Process.myUserHandle().hashCode()
        // su can inherit Android's per-app /data/user mount even with uid 0. Compare the
        // directories in the privileged process before resolving any package or opening files.
        val command = """
            set -e
            set -- /system/bin/app_process /system/bin ${RootWorker::class.java.name} $user
            if [ ! /data/user/$user -ef /proc/1/root/data/user/$user ]; then
                set -- /system/bin/nsenter -t 1 -m -- "$@"
            fi
            CLASSPATH='$apk' exec "$@"
        """.trimIndent()
        try {
            val child = ProcessBuilder("su", "-c", command).start()
            thread(name = "RootMedia-stderr", isDaemon = true) {
                try {
                    child.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { Log.w("RootMedia", it) }
                    }
                } catch (e: IOException) {
                    Log.w("RootMedia", "Root 诊断管道已关闭", e)
                }
            }
            val timeout = timer.schedule({ child.destroy() }, 45, TimeUnit.SECONDS)
            try {
                val pipe = RootPipe(DataInputStream(child.inputStream.buffered()),
                    DataOutputStream(child.outputStream.buffered())) { child.destroy() }
                pipe.handshake()
                return pipe
            } catch (failure: IOException) {
                child.destroy()
                throw failure
            } finally {
                timeout.cancel(false)
            }
        } catch (failure: IOException) {
            val error = IOException("Root 连接失败，请在权限管理器中允许青播使用 su 后重新扫描", failure)
            denied.value = error
            throw error
        }
    }

    @Synchronized
    private fun <T> usePipe(context: Context, action: (RootPipe) -> T): T {
        val pipe = connection(context)
        current = pipe
        expiry?.cancel(false)
        try {
            return action(pipe)
        } finally {
            expiry = timer.schedule({ expire(pipe) }, 30, TimeUnit.SECONDS)
        }
    }

    @Synchronized
    private fun expire(pipe: RootPipe) {
        if (current === pipe) {
            if (pipe.closeIfIdle()) current = null
            else expiry = timer.schedule({ expire(pipe) }, 30, TimeUnit.SECONDS)
        }
    }

    fun list(context: Context, uri: Uri, park: Boolean = false): List<RootItem> {
        val dir = path(uri, park)
        try {
            return usePipe(context) { it.list(dir, park) }
        } catch (e: IOException) {
            throw IOException("${label(uri)} · ${e.message}", e)
        }
    }

    fun parkTasks(context: Context) = usePipe(context) { it.parkTasks() }

    fun parkFile(context: Context, file: String, source: ParkSource) = usePipe(context) {
        when (source) {
            ParkSource.Database -> it.open(file, RootWorker.PARK_OPEN)
            is ParkSource.Folder -> it.open(file, RootWorker.PARK_MANUAL_OPEN, path(source.uri, park = true))
        }
    }

    fun open(context: Context, uri: Uri): MediaReader {
        if (ParkLibrary.isPark(uri)) return ParkLibrary.open(context, uri)
        val file = authorizedPath(uri, NpPrefs.roots(context))
        return usePipe(context) { it.open(file) }
    }
}

internal interface MediaReader : Closeable {
    val size: Long
    val modified: Long
    fun read(offset: Long, count: Int, buffer: ByteArray): Int
}

internal class RootFile(private val pipe: RootPipe, private val id: Int,
    override val size: Long, override val modified: Long) : MediaReader {
    override fun read(offset: Long, count: Int, buffer: ByteArray) = pipe.read(id, offset, count, buffer)
    override fun close() = pipe.closeFile(id)
}

/** One serialized request per operation, with independent file positions for concurrent decoders. */
internal class RootPipe(private val input: DataInputStream, private val out: DataOutputStream,
    private val terminate: () -> Unit) {
    private class FileError(message: String) : IOException(message)
    private var handles = 0
    @Volatile var broken = false
        private set

    @Synchronized
    fun closeIfIdle(): Boolean {
        if (broken) return true
        if (handles != 0) return false
        out.close()
        return true
    }

    fun handshake() {
        if (input.readInt() != RootWorker.MAGIC) throw IOException("Root 协议错误")
    }

    private fun status(): Boolean = when (input.readUnsignedByte()) {
        0 -> false
        1 -> true
        2 -> throw FileError(input.readUTF())
        else -> throw IOException("Root 数据异常")
    }

    @Synchronized
    private fun <T> request(op: Int, send: DataOutputStream.() -> Unit, receive: () -> T): T {
        try {
            out.writeByte(op)
            out.send()
            out.flush()
            return receive()
        } catch (e: FileError) {
            throw e
        } catch (e: IOException) {
            broken = true
            terminate()
            throw IOException("Root 连接中断，请重新扫描", e)
        }
    }

    fun list(path: String, park: Boolean = false) = request(if (park) RootWorker.PARK_LIST else RootWorker.LIST, { writeUTF(path) }) {
        buildList {
            while (status()) add(RootItem(input.readUTF(), input.readBoolean(), input.readLong(), input.readLong()))
        }
    }

    fun parkTasks() = request(RootWorker.PARK_TASKS, {}) {
        buildList {
            while (status()) {
                val directory = input.readUTF()
                val length = input.readInt()
                if (length !in 1..ParkDatabase.LIMIT) throw IOException("Root 返回了无效的任务长度")
                add(directory to ByteArray(length).also(input::readFully).decodeToString())
            }
        }
    }

    fun open(path: String, op: Int = RootWorker.OPEN, root: String? = null) = request(op, {
        writeUTF(path)
        if (op == RootWorker.PARK_MANUAL_OPEN) writeUTF(requireNotNull(root))
    }) {
        status()
        handles++
        RootFile(this, input.readInt(), input.readLong(), input.readLong())
    }

    fun read(id: Int, offset: Long, count: Int, buffer: ByteArray) = request(RootWorker.READ, {
        writeInt(id)
        writeLong(offset)
        writeInt(count)
    }) {
        status()
        val n = input.readInt()
        input.readFully(buffer, 0, n)
        n
    }

    fun closeFile(id: Int) {
        request(RootWorker.CLOSE, { writeInt(id) }) {
            handles--
            status()
        }
    }
}

package com.novaplayer.app.data

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants.*
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/** Runs from the installed APK. Only the parent's private pipes carry requests and results. */
internal object RootWorker {
    const val MAGIC = 0x4e505231
    const val LIST = 1
    const val OPEN = 2
    const val READ = 3
    const val CLOSE = 4
    const val PARK_TASKS = 5
    const val PARK_OPEN = 6
    const val PARK_LIST = 7
    const val PARK_MANUAL_OPEN = 8

    @JvmStatic
    fun main(args: Array<String>) {
        check(Os.getuid() == 0) { "未获得 Root 权限" }
        val user = args.single().toInt()
        val bases = mapOf(
            "external" to "/data/media/$user/Android/data",
            "private" to "/data/user/$user",
            "shared" to "/data/media/$user",
        )
        val input = DataInputStream(FileInputStream(FileDescriptor.`in`).buffered())
        val output = DataOutputStream(FileOutputStream(FileDescriptor.out).buffered())
        serve(bases, input, output)
    }

    // Pin each directory before looking up the next component. Never follow app-created links.
    private fun open(base: String, parts: List<String>, directory: Boolean): ParcelFileDescriptor {
        fun descend(parent: String, index: Int): ParcelFileDescriptor {
            val last = index == parts.lastIndex
            val name = parts[index]
            require(name.isNotEmpty() && name != "." && name != ".." && '\u0000' !in name)
            val fd = Os.open("$parent/$name", O_RDONLY or O_NOFOLLOW or O_NONBLOCK, 0)
            val file = try {
                val mode = Os.fstat(fd).st_mode
                val valid = if (directory || !last) S_ISDIR(mode) else S_ISREG(mode)
                if (!valid) throw IOException("文件类型不符 $name")
                ParcelFileDescriptor.dup(fd)
            } finally {
                Os.close(fd)
            }
            if (last) return file
            return file.use { descend("/proc/self/fd/${it.fd}", index + 1) }
        }
        if (parts.isEmpty()) return ParcelFileDescriptor.open(File(base), ParcelFileDescriptor.MODE_READ_ONLY)
        return descend(base, 0)
    }

    internal fun serve(bases: Map<String, String>, input: DataInputStream, out: DataOutputStream) {
        val files = mutableMapOf<Int, ParcelFileDescriptor>()
        var nextId = 1
        val buffer = ByteArray(256 * 1024)
        out.writeInt(MAGIC)
        out.flush()
        try {
            while (true) {
                val op = input.read()
                if (op == -1) break
                try {
                    when (op) {
                        PARK_TASKS -> {
                            ParkDatabase.read(bases.getValue("private")) { dir, bytes ->
                                out.writeByte(1)
                                out.writeUTF(dir)
                                out.writeInt(bytes.size)
                                out.write(bytes)
                            }
                            out.writeByte(0)
                        }
                        LIST, OPEN, PARK_OPEN, PARK_LIST, PARK_MANUAL_OPEN -> {
                            val path = input.readUTF().split('/')
                            val root = if (op == PARK_MANUAL_OPEN) input.readUTF() else null
                            when (op) {
                                PARK_LIST -> ParkPaths.checkFolder(path, browsing = true)
                                PARK_OPEN, PARK_MANUAL_OPEN -> ParkPaths.checkFile(path, root)
                                else -> require(path.first() != "shared")
                            }
                            val base = bases.getValue(path.first())
                            val parts = path.drop(1)
                            if (op == LIST || op == PARK_LIST) {
                                open(base, parts, true).use { dir ->
                                    val folder = File("/proc/self/fd/${dir.fd}")
                                    val names = folder.list() ?: throw IOException("无法列出目录")
                                    for (name in names) {
                                        val stat = Os.lstat("$folder/$name")
                                        val isDir = S_ISDIR(stat.st_mode)
                                        val include = when {
                                            op == LIST -> isDir || (parts.isNotEmpty() && S_ISREG(stat.st_mode)
                                                && MediaTypes.video(name) != null)
                                            isDir && (name.endsWith(".part.hls") || name.endsWith(".part.tracks")) -> false
                                            isDir -> when {
                                                path.first() == "shared" -> parts.isNotEmpty() || !name.equals("Android", true)
                                                parts.size == 1 -> name == "files"
                                                else -> true
                                            }
                                            else -> S_ISREG(stat.st_mode) && (name == "bundle.json" || ParkPaths.isVideoFile(name))
                                        }
                                        if (include) {
                                            out.writeByte(1)
                                            out.writeUTF(name)
                                            out.writeBoolean(isDir)
                                            out.writeLong(stat.st_size)
                                            out.writeLong(stat.st_mtime * 1000)
                                        }
                                    }
                                    out.writeByte(0)
                                }
                            } else {
                                if (op == OPEN) require(parts.size >= 2 && MediaTypes.video(parts.last()) != null)
                                val file = open(base, parts, false)
                                val id = nextId++
                                files[id] = file
                                val stat = Os.fstat(file.fileDescriptor)
                                out.writeByte(0)
                                out.writeInt(id)
                                out.writeLong(stat.st_size)
                                out.writeLong(stat.st_mtime * 1000)
                            }
                        }
                        READ -> {
                            val file = files.getValue(input.readInt())
                            val offset = input.readLong()
                            val count = input.readInt()
                            require(count in 0..buffer.size && offset >= 0)
                            val n = Os.pread(file.fileDescriptor, buffer, 0, count, offset)
                            out.writeByte(0)
                            out.writeInt(n)
                            out.write(buffer, 0, n)
                        }
                        CLOSE -> {
                            checkNotNull(files.remove(input.readInt())).close()
                            out.writeByte(0)
                        }
                        else -> error("未知的读取操作 $op")
                    }
                } catch (e: ErrnoException) {
                    out.writeByte(2)
                    out.writeUTF(e.toString())
                } catch (e: IOException) {
                    out.writeByte(2)
                    out.writeUTF(e.toString().removePrefix("java.io.IOException: "))
                }
                out.flush()
            }
        } finally {
            files.values.forEach { it.close() }
        }
    }
}

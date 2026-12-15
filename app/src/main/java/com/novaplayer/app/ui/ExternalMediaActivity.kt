package com.novaplayer.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.data.RootMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Receives a single temporary, read-only media grant; never accepts filesystem paths. */
class ExternalMediaActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = intent
        val uri = externalMediaUri(incoming)
        val type = incoming.type.orEmpty()
        if (uri == null || !(type.startsWith("audio/") || type.startsWith("video/")) ||
            checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            cannotOpen()
            return
        }
        lifecycleScope.launch {
            val entry = withContext(Dispatchers.IO) {
                try {
                    val resolver = contentResolver
                    resolver.openFileDescriptor(uri, "r")?.use { } ?: return@withContext null
                    val name = runCatching {
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull()
                    MediaEntry(uri, name?.takeIf { it.isNotBlank() }?.take(300) ?: "外部媒体", type.startsWith("video/"))
                } catch (_: SecurityException) {
                    null
                } catch (_: java.io.IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            if (entry == null) {
                cannotOpen()
            } else if (!isFinishing) {
                // Keep the player in the same task, whose lifetime bounds the incoming grant.
                startActivity(Intent(this@ExternalMediaActivity, PlayerActivity::class.java).apply {
                    data = uri
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    putParcelableArrayListExtra(PlayerActivity.EXTRA_ENTRIES, arrayListOf(entry))
                    putExtra(PlayerActivity.EXTRA_TEMPORARY_MEDIA, true)
                })
                finish()
            }
        }
    }

    private fun cannotOpen() {
        Toast.makeText(this, "无法读取该媒体。请用来源应用分享这个文件，或先导出到音乐／影片文件夹。", Toast.LENGTH_LONG).show()
        finish()
    }
}

@Suppress("DEPRECATION")
internal fun externalMediaUri(incoming: Intent): Uri? {
    val uri = try {
        when (incoming.action) {
            Intent.ACTION_VIEW -> incoming.data
            Intent.ACTION_SEND -> incoming.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
    } catch (_: RuntimeException) {
        null
    }
    return uri?.takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() && !RootMedia.isRoot(it) }
}

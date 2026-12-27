package com.novaplayer.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.*
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.novaplayer.app.data.MediaLibraryCache
import com.novaplayer.app.data.MediaScanner
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.data.RootMedia
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.Playlist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal typealias PlayQueue = (List<MediaEntry>, Int) -> Unit

@Stable
internal class LibraryState(private val context: Application) : AndroidViewModel(context) {
    var roots by mutableStateOf(NpPrefs.roots(context))
        private set
    val hasRoot get() = roots.any { RootMedia.isRoot(it.toUri()) }
    var scanned by mutableStateOf<List<MediaEntry>>(emptyList())
        private set
    val parkConnection = ParkConnection(context, viewModelScope)
    val loading get() = scanning || parkConnection.loading
    private var scanning by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
        private set
    private var scanJob: Job? = null
    var textScale by mutableFloatStateOf(NpPrefs.textScale(context))
        private set
    var playlists by mutableStateOf(NpPrefs.playlists(context))
        private set
    var recent by mutableStateOf(NpPrefs.history(context))
        private set
    var positions by mutableStateOf<Map<Uri, Long>>(emptyMap())
        private set
    var selectedForPlaylist by mutableStateOf(listOf<Uri>())

    init {
        scanJob = viewModelScope.launch { scan(useCache = true, retryRoot = false) }
        // Returning from the player or rotating the screen does not reopen the app.
        // Keep ordinary media usable even while a Root authorization prompt is pending.
        viewModelScope.launch {
            ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                parkConnection.refreshSaved()
            }
        }
    }

    fun refreshRecent() {
        recent = NpPrefs.history(context)
        positions = recent.associate { it.uri to NpPrefs.loadPosition(context, it.uri.toString()) }
    }

    fun clearRecent() {
        NpPrefs.clearHistory(context)
        refreshRecent()
    }

    fun updateScale(scale: Float) {
        NpPrefs.setTextScale(context, scale)
        textScale = scale
    }

    fun addRoot(uri: Uri) {
        NpPrefs.addRoot(context, uri.toString())
        roots = NpPrefs.roots(context)
        startScan(retryRoot = false)
    }

    fun removeRoot(uri: Uri) {
        val resolver = context.contentResolver
        if (!RootMedia.isRoot(uri) && resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        NpPrefs.removeRoot(context, uri.toString())
        scanned = scanned.filterNot { it.uri.toString().startsWith("$uri/") }
        roots = NpPrefs.roots(context)
        startScan(retryRoot = false)
    }

    fun rescan() {
        parkConnection.refreshSaved()
        startScan(retryRoot = hasRoot)
    }

    private fun startScan(retryRoot: Boolean) {
        val previous = scanJob
        previous?.cancel()
        scanJob = viewModelScope.launch {
            previous?.join()
            scan(useCache = false, retryRoot = retryRoot)
        }
    }

    private suspend fun scan(useCache: Boolean, retryRoot: Boolean) {
        val directories = roots
        scanning = true
        error = null
        try {
            if (retryRoot) withContext(Dispatchers.IO) { RootMedia.retryAuthorization() }
            if (directories.isEmpty()) {
                scanned = emptyList()
                return
            }
            val cached = if (useCache) MediaLibraryCache.load(context, directories) else null
            if (cached != null) {
                scanned = cached
            } else {
                MediaScanner.clearDurationCache()
                val found = MediaScanner.scanRoots(context, directories)
                scanned = found
                val complete = MediaScanner.enrichDurations(context, found)
                scanned = complete
                MediaLibraryCache.save(context, directories, complete)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // SAF、Root、媒体缓存均在此任务边界报告失败。
            Log.e("MediaLibrary", "媒体库更新失败", failure)
            error = "媒体库更新失败 · ${failure.localizedMessage}"
        } finally {
            scanning = false
        }
    }

    fun create(name: String): Playlist {
        val created = NpPrefs.createPlaylist(context, name)
        playlists = NpPrefs.playlists(context)
        return created
    }

    fun rename(playlist: Playlist, name: String) {
        val updated = playlists.map { if (it.id == playlist.id) it.copy(name = name) else it }
        NpPrefs.savePlaylists(context, updated)
        playlists = updated
    }

    fun delete(playlist: Playlist) {
        NpPrefs.deletePlaylist(context, playlist.id)
        playlists = NpPrefs.playlists(context)
    }

    fun add(playlist: Playlist, entries: List<MediaEntry>): Int {
        val count = NpPrefs.addToPlaylist(context, playlist.id, entries)
        playlists = NpPrefs.playlists(context)
        return count
    }

    fun remove(playlist: Playlist, entry: MediaEntry) {
        NpPrefs.removeFromPlaylist(context, playlist.id, entry.uri.toString())
        playlists = NpPrefs.playlists(context)
    }
}

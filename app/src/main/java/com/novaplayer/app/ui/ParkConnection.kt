package com.novaplayer.app.ui

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkSource
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONException

/** The home screen and the download browser share one operation across navigation and rotation. */
@Stable
internal class ParkConnection(private val context: Context, private val scope: CoroutineScope) {
    private var operation: Job? = null
    var saved by mutableStateOf(NpPrefs.parkSource(context))
        private set
    var loading by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var target by mutableStateOf<ParkSource?>(null)
        private set

    fun refreshSaved() {
        // A pending manual choice takes precedence over a foreground event.
        if (operation?.isActive != true) saved?.let { connect(it) }
    }

    fun retry() = update(target)
    fun connect(source: ParkSource) = update(source)
    fun disconnect() = update(null)

    private fun update(source: ParkSource?) {
        // A folder picker or confirmation can stay open while the app goes into
        // the background. Finish any foreground refresh before applying that choice.
        val previous = operation
        operation = scope.launch {
            previous?.join()
            target = source
            loading = true
            failure = null
            try {
                if (source == null) ParkLibrary.disconnect(context)
                else ParkLibrary.refresh(context, source)
                saved = source
            } catch (e: IOException) {
                failure = if (source == null) "断开失败 · ${e.message}" else "读取失败 · ${e.message}"
            } catch (e: JSONException) {
                failure = "下载清单格式错误 · ${e.message}"
            } catch (e: IllegalArgumentException) {
                failure = "资源校验失败 · ${e.message}"
            } catch (e: SecurityException) {
                failure = "目录授权失败 · ${e.message}"
            } finally {
                loading = false
            }
        }
    }
}

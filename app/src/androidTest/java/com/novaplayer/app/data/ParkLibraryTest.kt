package com.novaplayer.app.data

import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.novaplayer.app.model.MediaEntry
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ParkLibraryTest {
    private val app = ParkDatabase.PACKAGE
    private val dir = "/storage/emulated/0/Android/data/$app/files/downloads/" +
        ParkPaths.digest("source") + "/" + ParkPaths.digest("work")
    private fun info() = JSONObject("""{"source":"source","id":"work","title":"Album",
        "chapters":[{"id":"b","title":"Second"},{"id":"a","title":"First"},{"id":"c","title":"Pending"}],
        "completed":["a","b"]}""")

    @Test fun readOnlyQueryIncludesCompletedEpisodesInCatalogOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = File(context.cacheDir, "park-test")
        val folder = base.resolve("$app/files/park")
        check(folder.mkdirs())
        val database = File(folder, "park.db")
        try {
            val task = info().put("media","video").put("item", JSONObject(
                """{"source":"source","id":"work","title":"Album","extra":"unused"}"""))
            val files = JSONObject()
            for (id in listOf("a","b")) files.put(id, "episode_${ParkPaths.digest(id)}/video_0p.mp4")
            task.put("videoFiles", files)
            SQLiteDatabase.openOrCreateDatabase(database, null).use { db ->
                db.execSQL("CREATE TABLE download_tasks(dir TEXT, json TEXT, created_at INTEGER)")
                fun insert() = db.execSQL("INSERT INTO download_tasks VALUES(?,?,1)",arrayOf(dir, task.toString()))
                insert()
                task.put("deletingChapters", JSONArray().put("a"))
                insert()
                task.remove("deletingChapters")
                task.put("completed", JSONArray())
                insert()
            }
            val original = database.readBytes()
            val rows = mutableListOf<ParkWork>()
            ParkDatabase.read(base.path) { path, bytes ->
                val text = bytes.decodeToString()
                assertFalse(text.contains("unused"))
                rows.add(ParkLibrary.parse(path, JSONObject(text), 0) { error("unexpected bundle") })
            }
            assertArrayEquals(original, database.readBytes())
            assertEquals(listOf("Second","First"), rows.single().tracks.map { it.name })
            assertTrue(rows.single().video)
        } finally {
            SQLiteDatabase.deleteDatabase(database)
            check(folder.delete() && folder.parentFile!!.delete() && base.resolve(app).delete() && base.delete())
        }
    }

    @Test fun bundleRestoresTreeAndMatchesAssociatedAndSameNameSubtitles() {
        val task = info().put("media","bundle").put("completed", JSONArray().put("a"))
        val manifest = JSONObject("""{"complete":true,"entries":[
            {"id":"d","type":"directory","name":"Disc"},
            {"id":"1","type":"audio","parent":"d","name":"Song.wav","file":"${ParkPaths.digest("1")}.wav","size":700,"subtitleIds":["2"]},
            {"id":"2","type":"subtitle","parent":"d","name":"English.vtt","file":"${ParkPaths.digest("2")}.vtt","size":50},
            {"id":"3","type":"subtitle","parent":"d","name":"Song.lrc","file":"${ParkPaths.digest("3")}.lrc","size":80}
        ]}""")
        val work = ParkLibrary.parse(dir, task, 0) { path ->
            assertTrue(path.endsWith("/${ParkPaths.digest("a")}/bundle.json"))
            manifest.toString()
        }
        val track = work.tracks.single()
        assertFalse(work.video)
        assertEquals(listOf("First","Disc"), track.folders)
        assertEquals(listOf("English.vtt","Song.lrc"), track.subtitles.map { it.title })
        manifest.put("complete",false)
        assertThrows(IllegalArgumentException::class.java) { ParkLibrary.parse(dir,task,0) { manifest.toString() } }
        manifest.put("complete",true)
        manifest.getJSONArray("entries").getJSONObject(0).put("parent","d")
        assertThrows(IllegalArgumentException::class.java) { ParkLibrary.parse(dir,task,0) { manifest.toString() } }
    }

    @Test fun missingApplicationDoesNotCreateFiles() {
        val base = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "absent-app")
        assertThrows(IOException::class.java) { ParkDatabase.read(base.path) { _, _ -> fail() } }
        assertFalse(base.exists())
    }

    @Test fun mixedLibraryDeduplicatesPathsButPreservesUnrelatedFilesAndMetadata() {
        val song = ParkTrack("private/example/files/Music/song.wav", "Song", emptyList(), false, 42, emptyList())
        val video = ParkTrack("shared/Movies/clip.mp4", "Clip", emptyList(), true, 99, emptyList())
        val catalog = ParkCatalog(listOf(ParkWork("work", "Album", "Source", listOf(song, video, song))), ParkSource.Database)
        val copy = MediaEntry(Uri.parse("content://another/song.wav"), "Song", false)
        val root = MediaEntry(Uri.parse("content://${RootMedia.AUTHORITY}/${song.path}"), "song", false, 42, 3000)
        val saf = MediaEntry(Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMovies/document/primary%3AMovies%2Fclip.mp4"),
            "clip", true, 99, 5000)
        val library = catalog.mergedWith(listOf(copy, root, saf))
        assertEquals(listOf(copy.uri, song.uri, video.uri), library.map { it.uri })
        assertEquals(listOf("Song", "Album · Song", "Album · Clip"), library.map { it.displayName })
        assertEquals(listOf(0L, 3000L, 5000L), library.map { it.durationMs })
        assertEquals(2, catalog.mergedWith(emptyList()).size)
    }
}

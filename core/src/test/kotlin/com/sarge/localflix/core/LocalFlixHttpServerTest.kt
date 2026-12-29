package com.sarge.localflix.core

import com.sarge.localflix.core.domain.AudioTrackInfo
import com.sarge.localflix.core.domain.EmbeddedSubInfo
import com.sarge.localflix.core.domain.ImageCodecPort
import com.sarge.localflix.core.domain.InspectedVideo
import com.sarge.localflix.core.domain.MediaProbe
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.ServerConfigPort
import com.sarge.localflix.core.domain.StaticAssetPort
import com.sarge.localflix.core.domain.TranscoderPort
import com.sarge.localflix.core.domain.VideoInspectorPort
import com.sarge.localflix.core.domain.VideoTrackInfo
import com.sarge.localflix.core.http.LocalFlixHttpServer
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.PosterRepository
import com.sarge.localflix.core.service.ProgressStore
import com.sarge.localflix.core.storage.FileSystemStorageAdapter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files

class LocalFlixHttpServerTest {
    /** A POST body the server leaves unread would be glued onto the next request of a reused connection. */
    @Test
    fun rescanWithBodyKeepsConnectionUsable() {
        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            val out = socket.getOutputStream()
            val input = socket.getInputStream()
            fun exchange(request: String): String {
                out.write(request.toByteArray())
                out.flush()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) head.append(input.read().also { assertTrue(it >= 0) }.toChar())
                val length = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
                repeat(length) { input.read() }
                return head.lineSequence().first()
            }
            assertTrue(exchange("POST /api/rescan HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}").contains("200"))
            assertTrue(exchange("GET /api/ping HTTP/1.1\r\nHost: x\r\n\r\n").contains("200"))
        }
    }

    private lateinit var tempDir: File
    private lateinit var moviesDir: File
    private lateinit var dataDir: File
    private lateinit var server: LocalFlixHttpServer
    private var port: Int = 0

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("localflix-core-test").toFile()
        moviesDir = File(tempDir, "movies").apply { mkdirs() }
        dataDir = File(tempDir, "data").apply { mkdirs() }

        val sciFi = File(moviesDir, "SciFi").apply { mkdirs() }
        File(sciFi, "Arrival.2016.1080p.mp4").writeBytes("0123456789ABCDEF".toByteArray(Charsets.UTF_8))
        File(sciFi, "Arrival.2016.1080p.en.srt").writeText("1\n00:00:01,000 --> 00:00:02,500\nHello world\n", Charsets.UTF_8)

        port = ServerSocket(0).use { it.localPort }

        val config = object : ServerConfigPort {
            override var tmdbKey: String? = null
            override var remoteAdmin: Boolean = false
            override var port: Int = this@LocalFlixHttpServerTest.port
            override val hasConfiguredFolder: Boolean = true
            override val moviesDirDisplay: String get() = moviesDir.absolutePath
            override val subtitleDirDisplay: String = ""
            override val canEditFoldersFromWeb: Boolean = true
            override fun updateFoldersFromWeb(moviesDir: String?, subtitleDir: String?): String? = null
        }

        val storage = FileSystemStorageAdapter({ listOf(moviesDir) })
        val catalog = LibraryCatalog(storage, dataDir)
        val codec = object : ImageCodecPort {
            override fun resizeToJpeg(raw: ByteArray, maxWidth: Int, quality: Int): ByteArray = raw
            override fun readImageWidth(file: File): Int = 300
            override fun scoreLuminance(jpegBytes: ByteArray): Double = 10.0
        }
        val inspector = object : VideoInspectorPort {
            override fun open(movie: MovieItem): InspectedVideo? = null
        }
        val posters = PosterRepository(dataDir, File(tempDir, "cache"), catalog, storage, codec, inspector)
        val progress = ProgressStore(dataDir)
        val assets = object : StaticAssetPort {
            override fun openAsset(relativePath: String): InputStream? =
                if (relativePath == "static/index.html") ByteArrayInputStream("<html>LocalFlix</html>".toByteArray()) else null
        }
        val transcoder = object : TranscoderPort {
            override val isAvailable: Boolean = true
            override fun probe(movie: MovieItem): MediaProbe = MediaProbe(
                duration = 6960.0,
                video = VideoTrackInfo("h264", 1920, 1080),
                audio = listOf(AudioTrackInfo(0, "aac", "eng", "Main", 2)),
                subs = listOf(EmbeddedSubInfo(0, "subrip", "spa", "Spanish")),
            )
            override fun openTranscodeStream(movie: MovieItem, startSec: Double, audioTrack: Int, copyVideo: Boolean): InputStream =
                ByteArrayInputStream("MP4DATA".toByteArray())
            override fun extractEmbeddedSubSrt(movie: MovieItem, subIndex: Int): ByteArray =
                "1\n00:00:03,000 --> 00:00:04,000\nHola\n".toByteArray(Charsets.UTF_8)
        }

        server = LocalFlixHttpServer(
            port = port,
            host = "127.0.0.1",
            config = config,
            storage = storage,
            catalog = catalog,
            posters = posters,
            progressStore = progress,
            assets = assets,
            transcoder = transcoder,
        )
        server.start(5000, false)
    }

    @After
    fun tearDown() {
        runCatching { server.stop() }
        tempDir.deleteRecursively()
    }

    @Test
    fun servesMoviesRangeEmbeddedSubtitlesTranscodeAndProgress() {
        val movies = JSONArray(httpGet("/api/movies"))
        assertEquals(1, movies.length())
        val first = movies.getJSONObject(0)
        assertEquals("Arrival", first.getString("title"))
        assertEquals(2016, first.getInt("year"))
        assertEquals(1, first.getInt("subs"))
        val mid = first.getString("id")

        val detail = JSONObject(httpGet("/api/movies/$mid"))
        assertEquals("h264", detail.getJSONObject("probe").getJSONObject("video").getString("codec"))
        assertEquals(1, detail.getJSONArray("tracks").length())

        // Range request
        val rangeConn = (URL("http://127.0.0.1:$port/media/$mid").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Range", "bytes=4-9")
        }
        assertEquals(206, rangeConn.responseCode)
        assertEquals("456789", rangeConn.inputStream.bufferedReader().readText())
        rangeConn.disconnect()

        // Embedded subtitle VTT
        val vtt = httpGet("/api/embedded-subtitle/$mid/0.vtt")
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("Hola"))

        // Transcode stream
        assertEquals("MP4DATA", httpGet("/transcode/$mid?start=15&audio=0"))

        // Progress conflict resolution (older timestamp must not overwrite newer timestamp)
        httpPost("/api/progress", """{"id":"$mid","seconds":120,"duration":600,"watched":false,"updatedAt":2000}""")
        httpPost("/api/progress", """{"id":"$mid","seconds":30,"duration":600,"watched":false,"updatedAt":1000}""")
        val prog = JSONArray(httpGet("/api/progress"))
        assertEquals(120.0, prog.getJSONObject(0).getDouble("t"), 0.01)
    }

    @Test
    fun mainGenreBecomesTheCategoryAndTheFolderIsTheFallback() {
        val before = JSONArray(httpGet("/api/movies")).getJSONObject(0)
        val mid = before.getString("id")
        val folderCat = before.getString("category")
        val folderCatId = before.getString("cat")

        val img = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        img.createContext("/p.jpg") { ex ->
            val bytes = "FAKEJPEG".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        img.start()
        try {
            val url = "http://127.0.0.1:${img.address.port}/p.jpg"
            httpPost("/api/poster/$mid", JSONObject().put("url", url).put("genres", JSONArray(listOf("Sci-Fi", "Drama"))).toString())
            val after = JSONArray(httpGet("/api/movies")).getJSONObject(0)
            assertEquals("Sci-Fi", after.getString("category"))
            assertEquals("sci-fi", after.getString("cat"))
            assertEquals("Drama", after.getJSONArray("genres").getString(1))
            assertEquals("Sci-Fi", JSONObject(httpGet("/api/movies/$mid")).getString("category"))

            // a pick with no genres (for example an IMDb poster) goes back to the folder
            httpPost("/api/poster/$mid", JSONObject().put("url", url).toString())
            val noGenre = JSONArray(httpGet("/api/movies")).getJSONObject(0)
            assertEquals(folderCat, noGenre.getString("category"))
            assertEquals(folderCatId, noGenre.getString("cat"))

            httpPost("/api/poster/$mid", JSONObject().put("url", url).put("genres", JSONArray(listOf("Horror"))).toString())
            httpPost("/api/poster/$mid", """{"reset":true}""")
            assertEquals(folderCat, JSONArray(httpGet("/api/movies")).getJSONObject(0).getString("category"))
        } finally {
            img.stop(0)
        }
    }

    @Test
    fun savesOverviewWithPosterAndClearsItOnReset() {
        val mid = JSONArray(httpGet("/api/movies")).getJSONObject(0).getString("id")
        assertEquals("", JSONObject(httpGet("/api/movies/$mid")).getString("overview"))

        val img = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        img.createContext("/p.jpg") { ex ->
            val bytes = "FAKEJPEG".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        img.start()
        try {
            val url = "http://127.0.0.1:${img.address.port}/p.jpg"
            httpPost("/api/poster/$mid", JSONObject().put("url", url).put("overview", "  A linguist meets aliens.  ").toString())
            assertEquals("A linguist meets aliens.", JSONObject(httpGet("/api/movies/$mid")).getString("overview"))
            assertEquals("A linguist meets aliens.", File(dataDir, "overviews.json").readText().let { JSONObject(it).getString(mid) })

            httpPost("/api/poster/$mid", """{"reset":true}""")
            assertEquals("", JSONObject(httpGet("/api/movies/$mid")).getString("overview"))
        } finally {
            img.stop(0)
        }
    }

    private fun httpGet(path: String): String {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        return try {
            assertEquals(200, c.responseCode)
            c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun httpPost(path: String, jsonBody: String): String {
        val c = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        return try {
            c.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            assertEquals(200, c.responseCode)
            c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }
}


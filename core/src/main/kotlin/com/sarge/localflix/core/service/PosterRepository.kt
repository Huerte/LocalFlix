package com.sarge.localflix.core.service

import com.sarge.localflix.core.domain.ImageCodecPort
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.StoragePort
import com.sarge.localflix.core.domain.VideoInspectorPort
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue

/**
 * Automatic and manual poster management:
 * Automatic order: 0. TMDB poster, details and genres (only with a TMDB key and a connection),
 * then the offline fallback: 1. embedded video cover art, 2. sidecar image next to the movie, 3. best sampled video frame.
 */
class PosterRepository(
    dataDir: File,
    cacheDir: File,
    private val catalog: LibraryCatalog,
    private val storage: StoragePort,
    private val imageCodec: ImageCodecPort,
    private val videoInspector: VideoInspectorPort,
    initialCustomIds: Set<String> = emptySet(),
    /** The TMDB key, read each time so a key added later applies at once. Blank or null means no online lookup. */
    private val tmdbKey: () -> String? = { null },
) {
    private val dir = File(dataDir, "posters").apply { mkdirs() }
    private val frameDir = File(cacheDir, "frames").apply { mkdirs() }
    private val customFile = File(dataDir, "posters_custom.json")
    private val overviewFile = File(dataDir, "overviews.json")
    private val overviews = ConcurrentHashMap<String, String>()
    private val genreFile = File(dataDir, "genres.json")
    private val genreMap = ConcurrentHashMap<String, List<String>>()
    private val customIds = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val queue = LinkedBlockingQueue<MovieItem>()
    private val durations = ConcurrentHashMap<String, Double>()
    @Volatile private var tmdbPausedUntil = 0L
    private val pickLeft = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var picked = 0
    @Volatile private var unmatched = 0

    init {
        customIds.addAll(initialCustomIds)
        loadCustomFlags()
        loadOverviews()
        loadGenres()
        if (initialCustomIds.isNotEmpty()) persistCustomFlags()
        Thread({
            while (!Thread.currentThread().isInterrupted) {
                val movie = try {
                    queue.take()
                } catch (_: InterruptedException) {
                    break
                }
                try {
                    processAutomatic(movie)
                } catch (_: Throwable) {
                    failed += movie.id
                } finally {
                    queued -= movie.id
                }
            }
        }, "localflix-posters").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    fun file(id: String): File = File(dir, "$id.jpg")
    fun frameFile(id: String, index: Int): File = File(File(frameDir, id), "$index.jpg")
    fun pendingCount(): Int = queued.size
    fun overview(id: String): String = overviews[id].orEmpty()

    /** Saves (or, when blank, clears) the brief info chosen with a poster. Kept beside the posters, never in the video file. */
    fun setOverview(id: String, text: String?) {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) overviews.remove(id) else overviews[id] = t.take(2000)
        persistOverviews()
    }

    /** Genres of a movie from the online pick (TMDB). The first one is its main category; empty means "use the folder". */
    fun genres(id: String): List<String> = genreMap[id].orEmpty()

    fun setGenres(id: String, list: List<String>?) {
        val clean = list.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(5)
        if (clean.isEmpty()) genreMap.remove(id) else genreMap[id] = clean
        persistGenres()
    }

    fun duration(id: String): Double? = durations[id]

    fun state(movie: MovieItem): Pair<String, Long> {
        val f = file(movie.id)
        if (f.isFile) return "ready" to (f.lastModified() / 1000)
        return if (movie.id in queued) "pending" to 0L else "none" to 0L
    }

    /** How far "find posters for all movies" is: still to do, posters changed, movies with no match. */
    fun pickAllStatus(): Triple<Int, Int, Int> = Triple(pickLeft.get(), picked, unmatched)

    /**
     * Looks every movie up online and uses the closest match's poster, in the background. Posters chosen by hand stay
     * unless [replaceChosen] is set; a movie with no match keeps what it has either way.
     * Returns how many movies will be looked up; 0 when a run is already going or there is nothing to do.
     */
    @Synchronized
    fun pickAll(movies: List<MovieItem>, replaceChosen: Boolean = false): Int {
        if (pickLeft.get() > 0) return 0
        val chosenBefore = customIds.toSet()
        val todo = if (replaceChosen) movies else movies.filter { it.id !in chosenBefore }
        picked = 0
        unmatched = 0
        if (todo.isEmpty()) return 0
        pickLeft.set(todo.size)
        Thread({
            for (m in todo) {
                val ok = runCatching {
                    val hit = OnlinePosterClient.closest(m.title, m.year, tmdbKey()) ?: return@runCatching false
                    // Saved as a chosen poster, so a later refresh does not swap it back for a frame of the video.
                    // A poster picked by hand while this was running always wins.
                    if ((m.id in customIds && m.id !in chosenBefore) || !setImage(m.id, OnlinePosterClient.downloadImage(hit.full), byHand = true)) return@runCatching false
                    setOverview(m.id, hit.overview)
                    setGenres(m.id, hit.genres)
                    true
                }.getOrDefault(false)
                if (ok) picked++ else unmatched++
                pickLeft.decrementAndGet()
            }
        }, "localflix-pick-all").apply { isDaemon = true; start() }
        return todo.size
    }

    /** How many of these movies have a chosen poster. */
    fun chosenCount(movies: List<MovieItem>): Int = movies.count { it.id in customIds }

    fun schedule(movies: List<MovieItem>, refresh: Boolean = false) {
        for (m in movies) {
            if (m.id in queued) continue
            if (refresh && m.id !in customIds) {
                file(m.id).delete()
                failed -= m.id
                clearThumbs(m.id)
            }
            if (file(m.id).isFile || m.id in failed) continue
            queued += m.id
            queue.add(m)
        }
    }

    fun setImage(id: String, rawBytes: ByteArray, byHand: Boolean): Boolean {
        val jpeg = imageCodec.resizeToJpeg(rawBytes, maxWidth = 600, quality = 88) ?: return false
        val tmp = File(dir, "$id.tmp")
        return try {
            tmp.writeBytes(jpeg)
            val target = file(id)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
            clearThumbs(id)
            if (byHand) customIds += id else customIds -= id
            persistCustomFlags()
            failed -= id
            true
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    fun reset(id: String) {
        file(id).delete()
        clearThumbs(id)
        customIds -= id
        persistCustomFlags()
        setOverview(id, null)
        setGenres(id, null)
        failed -= id
        catalog.get(id)?.let { schedule(listOf(it)) }
    }

    fun thumb(id: String, width: Int): File? {
        val src = file(id).takeIf { it.isFile } ?: return null
        val w = width.coerceIn(120, 1080)
        val out = File(dir, "$id.t$w.jpg")
        if (out.isFile && out.lastModified() >= src.lastModified()) return out
        val origWidth = imageCodec.readImageWidth(src)
        if (origWidth in 1..w) return src
        val scaled = imageCodec.resizeToJpeg(src.readBytes(), maxWidth = w, quality = 85) ?: return src
        return try {
            out.writeBytes(scaled)
            out
        } catch (_: Exception) {
            src
        }
    }

    fun frames(movie: MovieItem, count: Int = 8): List<File> {
        val targetDir = File(frameDir, movie.id).apply { mkdirs() }
        val candidates = (0 until count).map { File(targetDir, "$it.jpg") }
        if (candidates.all { it.isFile }) return candidates
        val inspected = videoInspector.open(movie) ?: return candidates.filter { it.isFile }
        try {
            val dur = inspected.durationSeconds ?: return candidates.filter { it.isFile }
            durations[movie.id] = dur
            for (i in 0 until count) {
                val f = candidates[i]
                if (f.isFile) continue
                val t = dur * (0.06 + 0.88 * i / (count - 1).coerceAtLeast(1))
                val jpeg = inspected.extractFrameJpeg(t, maxWidth = 640) ?: continue
                runCatching { f.writeBytes(jpeg) }
            }
        } finally {
            runCatching { inspected.close() }
        }
        return candidates.filter { it.isFile }
    }

    /** Tries the TMDB match for [movie]. False means "use the offline fallback" (no key, no internet, no match). */
    private fun applyTmdb(movie: MovieItem): Boolean {
        val key = tmdbKey()?.trim().orEmpty()
        if (key.isEmpty() || System.currentTimeMillis() < tmdbPausedUntil) return false
        return try {
            val hit = OnlinePosterClient.bestTmdb(movie.title, movie.year, key) ?: return false
            val bytes = OnlinePosterClient.downloadImage(hit.full)
            if (!setImage(movie.id, bytes, byHand = false)) return false
            setOverview(movie.id, hit.overview)
            setGenres(movie.id, hit.genres)
            true
        } catch (_: Exception) {
            // Offline or TMDB refused: stop trying for a minute so a big library is not slowed by timeouts.
            tmdbPausedUntil = System.currentTimeMillis() + 60_000
            false
        }
    }

    private fun processAutomatic(movie: MovieItem) {
        if (applyTmdb(movie)) return
        val inspected = videoInspector.open(movie)
        try {
            inspected?.durationSeconds?.let { durations[movie.id] = it }
            inspected?.extractEmbeddedCover()?.let { cover ->
                if (setImage(movie.id, cover, byHand = false)) return
            }
            storage.findSidecarImage(movie)?.let { sidecar ->
                if (setImage(movie.id, sidecar, byHand = false)) return
            }
            if (inspected != null) {
                val dur = durations[movie.id] ?: 600.0
                var bestJpeg: ByteArray? = null
                var bestScore = -1.0
                for (pct in doubleArrayOf(0.10, 0.22, 0.35, 0.50, 0.65)) {
                    val frame = inspected.extractFrameJpeg(dur * pct, maxWidth = 640) ?: continue
                    val s = imageCodec.scoreLuminance(frame)
                    if (s > bestScore) {
                        bestScore = s
                        bestJpeg = frame
                    }
                }
                if (bestJpeg != null && setImage(movie.id, bestJpeg, byHand = false)) return
            }
            failed += movie.id
        } finally {
            runCatching { inspected?.close() }
        }
    }

    private fun clearThumbs(id: String) {
        dir.listFiles { f -> f.name.startsWith("$id.t") }?.forEach { it.delete() }
    }

    private fun loadCustomFlags() {
        if (!customFile.isFile) return
        runCatching {
            val arr = JSONArray(customFile.readText(Charsets.UTF_8))
            for (i in 0 until arr.length()) customIds += arr.getString(i)
        }
    }

    private fun loadOverviews() {
        if (!overviewFile.isFile) return
        runCatching {
            val o = JSONObject(overviewFile.readText(Charsets.UTF_8))
            o.keys().forEach { overviews[it] = o.getString(it) }
        }
    }

    private fun loadGenres() {
        if (!genreFile.isFile) return
        runCatching {
            val o = JSONObject(genreFile.readText(Charsets.UTF_8))
            o.keys().forEach { k ->
                val a = o.getJSONArray(k)
                genreMap[k] = (0 until a.length()).map { a.getString(it) }
            }
        }
    }

    private fun persistGenres() {
        runCatching {
            val o = JSONObject()
            genreMap.forEach { (k, v) -> o.put(k, JSONArray(v)) }
            genreFile.writeText(o.toString(), Charsets.UTF_8)
        }
    }

    private fun persistOverviews() {
        runCatching {
            val o = JSONObject()
            overviews.forEach { (k, v) -> o.put(k, v) }
            overviewFile.writeText(o.toString(), Charsets.UTF_8)
        }
    }

    private fun persistCustomFlags() {
        runCatching {
            val arr = JSONArray()
            customIds.forEach { arr.put(it) }
            customFile.writeText(arr.toString(), Charsets.UTF_8)
        }
    }
}


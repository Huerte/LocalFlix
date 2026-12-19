package com.sarge.localflix.core.domain

import java.io.File

const val DISCOVERY_PORT = 50505

object BrandLinks {
    const val KOFI = "https://ko-fi.com/huerte"
    const val GITHUB = "https://github.com/Huerte/LocalFlix"
    const val TMDB_KEY = "https://www.themoviedb.org/settings/api"
    const val TMDB = "https://www.themoviedb.org"
}

class MovieItem(
    val id: String,
    val storageKey: String,
    val localFile: File?,
    val name: String,
    val title: String,
    val year: Int?,
    val path: String,
    val ext: String,
    val size: Long,
    val folder: String,
    val cat: String,
    val category: String,
    val added: Long,
) {
    @Volatile
    var subs: Int = 0
}

class RawMediaFile(
    val storageKey: String,
    val name: String,
    val relativeDir: String,
    val size: Long,
    val lastModifiedSec: Long,
    val localFile: File? = null,
)

class Cue(val start: Double, val end: Double, val text: String)

class SubEntry(
    val id: String,
    val name: String,
    val ext: String,
    val lang: String,
    val kind: String,
    val dir: String,
    val keys: List<Pair<List<String>, Int?>>,
    val uploadId: String?,
    val open: () -> ByteArray,
)

class PosterCandidate(
    val source: String,
    val label: String,
    val thumb: String,
    val full: String,
    val overview: String = "",
    val genres: List<String> = emptyList(),
)

class VideoTrackInfo(val codec: String?, val width: Int?, val height: Int?)
class AudioTrackInfo(val index: Int, val codec: String?, val lang: String, val title: String, val channels: Int?)
class EmbeddedSubInfo(val index: Int, val codec: String?, val lang: String, val title: String)

class MediaProbe(
    val duration: Double?,
    val video: VideoTrackInfo?,
    val audio: List<AudioTrackInfo>,
    val subs: List<EmbeddedSubInfo>,
)


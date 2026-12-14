package com.example.musicplayer.data.lyrics

import android.util.Log
import com.example.musicplayer.data.local.MusicDatabase
import com.example.musicplayer.data.local.entity.LyricsEntity
import com.example.musicplayer.domain.model.Lyrics
import com.example.musicplayer.domain.model.Song
import com.example.musicplayer.domain.repository.LyricsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsRepositoryImpl @Inject constructor(
    private val db: MusicDatabase
) : LyricsRepository {

    private val TAG = "LyricsRepo"

    private val embeddedTitleRegex = Regex("""^(.+?)\s+["'](.+?)["']$""")

    // Strip noise from titles: (feat. ...), [Official Video], (Lyrics), etc.
    private fun normalizeTitle(title: String) = title
        .replace(Regex("""\s*[\(\[]feat\.?\s.*?[\)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[\(\[]ft\.?\s.*?[\)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[\(\[](official|lyric|audio|video|hd|hq|mv|live|acoustic|remix|radio edit).*?[\)\]]""", RegexOption.IGNORE_CASE), "")
        .trim()

    // Keep only the primary artist (before feat./ft./&/,)
    private fun normalizeArtist(artist: String) = artist
        .replace(Regex("""\s*(feat\.?|ft\.?)\s.*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[,&].*$"""), "")
        .trim()

    // Pick the result whose artist+title best matches what we're looking for
    private fun bestFromArray(json: String?, targetTitle: String, targetArtist: String?): Lyrics? {
        json ?: return null
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return null
        if (arr.length() == 0) return null

        var bestScore = -1
        var bestLyrics: Lyrics? = null
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val rTitle = obj.optString("trackName", "").lowercase().trim()
            val rArtist = obj.optString("artistName", "").lowercase().trim()
            val tTitle = targetTitle.lowercase().trim()
            val tArtist = targetArtist?.lowercase()?.trim() ?: ""

            val titleScore = when {
                rTitle == tTitle -> 100
                rTitle.contains(tTitle) || tTitle.contains(rTitle) -> 60
                else -> 0
            }
            val artistScore = when {
                tArtist.isEmpty() -> 0
                rArtist == tArtist -> 50
                rArtist.contains(tArtist) || tArtist.contains(rArtist) -> 25
                else -> 0
            }
            val score = titleScore + artistScore
            if (score > bestScore) {
                val lyrics = parseLrcLibObj(obj.toString())
                if (lyrics != null) { bestScore = score; bestLyrics = lyrics }
            }
        }
        // Require at least a decent title match to avoid completely wrong results
        return if (bestScore >= 60) bestLyrics else null
    }

    override suspend fun getLyrics(song: Song): Result<Lyrics?> {
        return try {
            val cached = db.lyricsDao().get(song.id)
            if (cached != null) {
                Log.d(TAG, "cache hit songId=${song.id} isManual=${cached.isManual}")
                val lyrics = cached.toLyrics()
                // Empty entity means previously not found — return null so ViewModel shows NOT_FOUND
                return Result.success(if (lyrics.lines.isNotEmpty()) lyrics else null)
            }
            Log.d(TAG, "fetching: '${song.title}' by '${song.artist}'")
            val fetched = fetchLyrics(song)
            // Cache the result (even null — stores empty sentinel to skip future network calls)
            db.lyricsDao().upsert(
                LyricsEntity(
                    songId = song.id,
                    lrcContent = if (fetched?.isSynced == true) LrcParser.toRawLrc(fetched.lines) else null,
                    plainContent = if (fetched?.isSynced == false) fetched.lines.joinToString("\n") { it.text } else null,
                    isSynced = fetched?.isSynced ?: false,
                    isManual = false
                )
            )
            Result.success(fetched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "getLyrics error", e)
            Result.failure(e)
        }
    }

    override suspend fun saveManualLyrics(songId: Long, text: String) {
        val parsed = LrcParser.parse(text)
        val isSynced = parsed.any { it.timeMs > 0 }
        db.lyricsDao().upsert(
            LyricsEntity(
                songId = songId,
                lrcContent = if (isSynced) text else null,
                plainContent = if (!isSynced) text else null,
                isSynced = isSynced,
                isManual = true
            )
        )
    }

    override suspend fun clearLyrics(songId: Long) = db.lyricsDao().delete(songId)

    // ── Main fetch orchestrator ───────────────────────────────────────────────

    private suspend fun fetchLyrics(song: Song): Lyrics? {
        val rawTitle = song.title.trim()
        val rawArtist = song.artist.trim().takeIf { it.isNotBlank() && it != "<unknown>" }

        val cleanTitle = normalizeTitle(rawTitle)
        val cleanArtist = rawArtist?.let { normalizeArtist(it) }

        // Handle "Artist "Song Title"" embedded-title compilation format
        val embeddedMatch = embeddedTitleRegex.matchEntire(rawTitle)
        val extractedTitle = embeddedMatch?.groupValues?.get(2)
        val extractedArtist = embeddedMatch?.groupValues?.get(1)

        // 1. Original metadata
        fetchFromLrcLib(rawTitle, rawArtist, song.duration)?.let { return it }

        // 2. Cleaned title/artist (removes feat., [Official Video], etc.)
        if (cleanTitle != rawTitle || cleanArtist != rawArtist) {
            Log.d(TAG, "retrying with cleaned title='$cleanTitle' artist='$cleanArtist'")
            fetchFromLrcLib(cleanTitle, cleanArtist, song.duration)?.let { return it }
        }

        // 3. Embedded-artist extraction
        if (extractedTitle != null) {
            Log.d(TAG, "retrying with extracted title='$extractedTitle' artist='$extractedArtist'")
            fetchFromLrcLib(extractedTitle, extractedArtist ?: cleanArtist, song.duration)
                ?.let { return it }
        }

        // 4. lyrics.ovh fallback (plain text, different database)
        val ovhArtist = extractedArtist ?: cleanArtist
        val ovhTitle = extractedTitle ?: cleanTitle
        if (ovhArtist != null) {
            fetchFromLyricsOvh(ovhTitle, ovhArtist)?.let { return it }
        }

        Log.d(TAG, "no lyrics found in any source for '${song.title}'")
        return null
    }

    // ── LRCLIB ───────────────────────────────────────────────────────────────

    private suspend fun fetchFromLrcLib(
        title: String,
        artist: String?,
        durationMs: Long
    ): Lyrics? = withContext(Dispatchers.IO) {
        val durationSec = (durationMs / 1000).toInt()
        Log.d(TAG, "LRCLIB: title='$title' artist='$artist' dur=$durationSec")

        // Strategy 1 — exact match with duration
        if (artist != null && durationSec > 0) {
            tryFetch(
                "https://lrclib.net/api/get?" +
                "track_name=${enc(title)}" +
                "&artist_name=${enc(artist)}" +
                "&duration=$durationSec"
            )?.let { parseLrcLibObj(it) }?.let { return@withContext it }
        }

        // Strategy 2 — track_name + artist_name search
        val searchUrl = buildString {
            append("https://lrclib.net/api/search?track_name=${enc(title)}")
            if (artist != null) append("&artist_name=${enc(artist)}")
        }
        bestFromArray(tryFetch(searchUrl), title, artist)?.let { return@withContext it }

        // Strategy 3 — q= combined query
        val q = if (artist != null) "${enc(artist)}+${enc(title)}" else enc(title)
        bestFromArray(tryFetch("https://lrclib.net/api/search?q=$q"), title, artist)
            ?.let { return@withContext it }

        null
    }

    private fun parseLrcLibObj(json: String): Lyrics? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() }
        return when {
            synced != null -> LrcParser.parse(synced).takeIf { it.isNotEmpty() }
                ?.let { Lyrics(lines = it, isSynced = true, isManual = false) }
            plain != null -> Lyrics(
                lines = LrcParser.plainToLines(plain),
                isSynced = false,
                isManual = false
            )
            else -> null
        }
    }

    // ── lyrics.ovh fallback ───────────────────────────────────────────────────

    private suspend fun fetchFromLyricsOvh(title: String, artist: String): Lyrics? =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "lyrics.ovh: '$title' by '$artist'")
            val url = "https://api.lyrics.ovh/v1/${enc(artist)}/${enc(title)}"
            val json = tryFetch(url) ?: return@withContext null
            val text = runCatching { JSONObject(json).getString("lyrics") }.getOrNull()
            if (text.isNullOrBlank()) return@withContext null
            Log.d(TAG, "lyrics.ovh: found ${text.lines().size} lines")
            Lyrics(lines = LrcParser.plainToLines(text), isSynced = false, isManual = false)
        }

    // ── HTTP helper ───────────────────────────────────────────────────────────

    private fun tryFetch(urlStr: String): String? {
        Log.d(TAG, "GET $urlStr")
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "MusicPlayerApp/1.0")
            conn.setRequestProperty("Lrclib-Client", "MusicPlayerApp v1.0")
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            val code = conn.responseCode
            Log.d(TAG, "HTTP $code ← $urlStr")
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.readText() ?: ""
                Log.w(TAG, "non-200: $err")
                return null
            }
            conn.inputStream.bufferedReader().readText().also {
                Log.d(TAG, "response length=${it.length}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "network error: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    private fun LyricsEntity.toLyrics(): Lyrics {
        val lines = when {
            isSynced && lrcContent != null -> LrcParser.parse(lrcContent)
            plainContent != null -> LrcParser.plainToLines(plainContent)
            else -> emptyList()
        }
        return Lyrics(lines = lines, isSynced = isSynced, isManual = isManual)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

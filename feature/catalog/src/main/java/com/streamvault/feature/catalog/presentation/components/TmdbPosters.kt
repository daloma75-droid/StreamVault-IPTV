package com.streamvault.feature.catalog.presentation.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.streamvault.domain.model.Movie
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Movie posters from TMDB, preferred over the provider's. The provider's stays when TMDB has no match. */
object TmdbPosters {
    private const val IMAGE_BASE = "https://image.tmdb.org/t/p/w500"
    private val requests = Semaphore(4)
    private val keyVersion = mutableIntStateOf(0)

    private val bracketed = Regex("""\[[^\]]*]|\|[^|]*\|""")
    private val prefix = Regex("""^\s*(?:(?:[A-Z]{2,3}|4K|LAT|LATAM)\s*(?:[|:]|\s[-–]\s)\s*)+""")
    private val year = Regex("""(?:\(|\s-\s)((?:19|20)\d{2})\)?\s*$""")
    private val tags = Regex(
        """\b(4K|UHD|FHD|HD|SD|1080P|720P|2160P|HDR|HEVC|H265|X265|MULTI|SUB|VOSE|LATINO|CASTELLANO)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun apiKey(context: Context): String =
        context.getSharedPreferences("tmdb", Context.MODE_PRIVATE).getString("api_key", "").orEmpty()

    fun setApiKey(context: Context, key: String) {
        val clean = key.trim()
        if (clean == apiKey(context)) return
        context.getSharedPreferences("tmdb", Context.MODE_PRIVATE).edit().putString("api_key", clean).apply()
        keyVersion.intValue++
    }

    /** Title and release year without the provider's language and quality decorations. */
    internal fun cleanTitle(name: String): Pair<String, String?> {
        var title = name.replace(bracketed, " ").replace(prefix, "").replace(tags, " ")
            .replace(Regex("""\(\s*\)"""), " ").trim()
        val found = year.find(title)?.takeIf { it.range.first > 0 }
        if (found != null) title = title.substring(0, found.range.first)
        return title.replace(Regex("""\s+"""), " ").trim(' ', '-', '.', '(') to found?.groupValues?.get(1)
    }

    @Composable
    fun rememberPosterUrl(movie: Movie): String? {
        val context = LocalContext.current.applicationContext
        val version = keyVersion.intValue
        val url by produceState(movie.posterUrl, movie.id, movie.name, movie.posterUrl, version) {
            value = movie.posterUrl
            value = resolve(context, movie) ?: movie.posterUrl
        }
        return url
    }

    private suspend fun resolve(context: Context, movie: Movie): String? = withContext(Dispatchers.IO) {
        val key = apiKey(context)
        if (key.isEmpty()) return@withContext null
        val (title, titleYear) = cleanTitle(movie.name)
        val releaseYear = titleYear ?: movie.year?.take(4)?.takeIf { it.toIntOrNull() != null }
        val tmdbId = movie.tmdbId?.takeIf { it > 0 }
        val cacheKey = tmdbId?.let { "id:$it" } ?: "q:${title.lowercase()}:${releaseYear.orEmpty()}"
        val cache = context.getSharedPreferences("tmdb_posters", Context.MODE_PRIVATE)
        cache.getString(cacheKey, null)?.let { return@withContext it.ifEmpty { null } }
        try {
            requests.withPermit {
                var path = tmdbId?.let { get("movie/$it?language=es-ES", key)?.posterPath() }
                if (path == null && title.isNotEmpty()) {
                    val query = "search/movie?language=es-ES&query=" + URLEncoder.encode(title, "UTF-8")
                    fun first(suffix: String): String? =
                        get(query + suffix, key)?.optJSONArray("results")?.optJSONObject(0)?.posterPath()
                    path = releaseYear?.let { first("&year=$it") } ?: first("")
                }
                val result = path?.let { IMAGE_BASE + it }
                cache.edit().putString(cacheKey, result.orEmpty()).apply()
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // Offline or a rejected key: nothing is cached, so it is tried again later.
        }
    }

    private fun JSONObject.posterPath(): String? =
        if (isNull("poster_path")) null else optString("poster_path").takeIf { it.startsWith("/") }

    /** Null for a title TMDB does not know; throws on any other failure so that it is not cached. */
    private fun get(path: String, key: String): JSONObject? {
        // A long "Read Access Token" goes in a header, the short v3 key in the URL.
        val token = key.startsWith("eyJ")
        val address = "https://api.themoviedb.org/3/$path" + if (token) "" else "&api_key=$key"
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        if (token) connection.setRequestProperty("Authorization", "Bearer $key")
        try {
            val code = connection.responseCode
            if (code == 404) return null
            check(code == 200) { "TMDB $code" }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}

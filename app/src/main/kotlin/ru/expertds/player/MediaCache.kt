package ru.expertds.player

import android.content.Context
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** Persistent disk cache for CMS-uploaded video. External streams and iframes bypass it. */
class MediaCache private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val maxBytes = 8L * 1024L * 1024L * 1024L
    private val database = StandaloneDatabaseProvider(appContext)
    val cache = SimpleCache(
        File(appContext.cacheDir, "gecko-media-cache"),
        LeastRecentlyUsedCacheEvictor(maxBytes), database
    )

    fun dataSourceFactory(userAgent: String, requestProperties: Map<String, String>): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(requestProperties)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(appContext, http))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun cachedBytes(): Long = try { cache.cacheSpace } catch (e: Exception) {
        Log.w("GeckoCache", "Cannot read cache size", e); 0L
    }

    companion object {
        @Volatile private var instance: MediaCache? = null
        fun get(context: Context): MediaCache = instance ?: synchronized(this) {
            instance ?: MediaCache(context).also { instance = it }
        }
    }
}

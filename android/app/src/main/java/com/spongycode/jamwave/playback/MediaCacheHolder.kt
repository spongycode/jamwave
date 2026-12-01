package com.spongycode.jamwave.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.spongycode.jamwave.data.OkHttpDownloader
import java.io.File

/**
 * Shared Media3 SimpleCache and OkHttp-backed CacheDataSource factory for progressive
 * streaming, instant local seeking, and background next-track pre-fetching.
 */
@OptIn(UnstableApi::class)
object MediaCacheHolder {

    private const val MAX_CACHE_BYTES = 250L * 1024L * 1024L

    lateinit var simpleCache: SimpleCache
        private set

    lateinit var cacheDataSourceFactory: CacheDataSource.Factory
        private set

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val cacheDir = File(appCtx.cacheDir, "jamwave_audio")
            val dbProvider = StandaloneDatabaseProvider(appCtx)
            simpleCache = SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                dbProvider,
            )

            val upstreamFactory = DefaultDataSource.Factory(
                appCtx,
                OkHttpDataSource.Factory(OkHttpDownloader.sharedHttpClient),
            )

            cacheDataSourceFactory = CacheDataSource.Factory()
                .setCache(simpleCache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

            initialized = true
        }
    }

    fun buildMediaSourceFactory(): DataSource.Factory = cacheDataSourceFactory

    /** Cache key per video and format, so bytes of different formats (m4a / webm) never mix. */
    fun cacheKey(videoId: String, itag: Int): String = "$videoId:$itag"

    fun prefetchToCache(streamUrl: String, cacheKey: String, bytesToPrefetch: Long = 512 * 1024L) {
        if (!initialized) return
        val dataSource = cacheDataSourceFactory.createDataSource()
        val dataSpec = DataSpec.Builder()
            .setUri(streamUrl)
            .setKey(cacheKey)
            .setLength(bytesToPrefetch)
            .build()
        val writer = CacheWriter(dataSource, dataSpec, null, null)
        writer.cache()
    }
}

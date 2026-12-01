package com.spongycode.jamwave

import android.app.Application
import com.spongycode.jamwave.data.YouTubeAudioRepository
import com.spongycode.jamwave.playback.JamWaveCoordinator
import com.spongycode.jamwave.playback.MediaCacheHolder

/** Initializes process-wide preferences, cache, and NewPipe extractor once on app startup. */
class JamWaveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        JamWaveCoordinator.init(this)
        MediaCacheHolder.init(this)
        YouTubeAudioRepository.init()
    }
}

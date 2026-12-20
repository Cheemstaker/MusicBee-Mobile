package com.musicbee.mobile

import android.app.Application
import com.musicbee.mobile.data.local.MediaStoreScanner
import com.musicbee.mobile.data.local.MusicBeeDatabase

class MusicBeeApplication : Application() {

    lateinit var database: MusicBeeDatabase
        private set

    lateinit var mediaScanner: MediaStoreScanner
        private set

    override fun onCreate() {
        super.onCreate()
        database = MusicBeeDatabase.getInstance(this)
        mediaScanner = MediaStoreScanner(this)
    }
}

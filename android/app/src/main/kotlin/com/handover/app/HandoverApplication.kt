package com.handover.app

import android.app.Application
import androidx.work.Configuration
import com.handover.core.data.sync.HandoverWorkerFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class HandoverApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HandoverWorkerFactory

    // WorkManager initialises on demand with this configuration (see AndroidManifest.xml).
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}

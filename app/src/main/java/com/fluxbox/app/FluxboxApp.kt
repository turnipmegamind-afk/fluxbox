package com.fluxbox.app

import android.app.Application
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.room.Room
import androidx.work.Configuration
import com.fluxbox.app.core.DownloadEngine
import com.fluxbox.app.data.DownloadDao
import com.fluxbox.app.data.FluxboxDatabase
import com.fluxbox.app.data.OkHttpTransport
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class FluxboxApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): FluxboxDatabase =
        Room.databaseBuilder(context, FluxboxDatabase::class.java, "fluxbox.db").build()

    @Provides
    fun dao(database: FluxboxDatabase): DownloadDao = database.downloads()

    @Provides
    @Singleton
    fun engine(): DownloadEngine = DownloadEngine(OkHttpTransport())
}

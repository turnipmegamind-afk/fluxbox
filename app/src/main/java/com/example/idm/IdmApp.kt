package com.example.idm

import android.app.Application
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.room.Room
import androidx.work.Configuration
import com.example.idm.core.DownloadEngine
import com.example.idm.data.DownloadDao
import com.example.idm.data.IdmDatabase
import com.example.idm.data.OkHttpTransport
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class IdmApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): IdmDatabase =
        Room.databaseBuilder(context, IdmDatabase::class.java, "idm.db").build()

    @Provides
    fun dao(database: IdmDatabase): DownloadDao = database.downloads()

    @Provides
    @Singleton
    fun engine(): DownloadEngine = DownloadEngine(OkHttpTransport())
}

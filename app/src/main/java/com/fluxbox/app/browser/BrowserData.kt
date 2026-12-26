package com.fluxbox.app.browser

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import javax.inject.Singleton

/** Riwayat dan bookmark dalam satu tabel. Satu baris per URL dan jenis. */
@Entity(tableName = "pages", primaryKeys = ["url", "bookmark"])
data class Page(
    val url: String,
    val bookmark: Boolean,
    val title: String,
    val time: Long = System.currentTimeMillis(),
)

@Dao
interface PageDao {
    @Query("SELECT * FROM pages WHERE bookmark = 1 ORDER BY title COLLATE NOCASE")
    fun bookmarks(): Flow<List<Page>>

    @Query("SELECT * FROM pages WHERE bookmark = 0 ORDER BY time DESC LIMIT 300")
    fun history(): Flow<List<Page>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(page: Page)

    @Query("DELETE FROM pages WHERE url = :url AND bookmark = :bookmark")
    suspend fun delete(url: String, bookmark: Boolean)

    @Query("DELETE FROM pages WHERE bookmark = 0")
    suspend fun clearHistory()
}

// Database terpisah, jadi tabel unduhan tidak perlu migrasi.
@Database(entities = [Page::class], version = 1, exportSchema = false)
abstract class BrowserDatabase : RoomDatabase() {
    abstract fun pages(): PageDao
}

@Module
@InstallIn(SingletonComponent::class)
object BrowserModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): BrowserDatabase =
        Room.databaseBuilder(context, BrowserDatabase::class.java, "browser.db").build()

    @Provides
    fun pages(database: BrowserDatabase): PageDao = database.pages()
}

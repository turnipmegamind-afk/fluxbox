package com.fluxbox.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import com.fluxbox.app.core.DownloadStatus
import com.fluxbox.app.core.Segment
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val userNamed: Boolean = false,
    val mime: String? = null,
    val total: Long = -1,
    val downloaded: Long = 0,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val error: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val connections: Int = 8,
    val limitKbps: Int = 0,
    val expectedSha256: String? = null,
    val actualSha256: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val outputUri: String? = null,
    val scheduledAt: Long? = null,
    val requireCharging: Boolean = false,
    val requireWifi: Boolean = false,
)

private const val PARENT_ID = "downloadId"

@Entity(
    tableName = "segments",
    primaryKeys = [PARENT_ID, "position"],
    foreignKeys = [ForeignKey(DownloadEntity::class, ["id"], [PARENT_ID], onDelete = ForeignKey.CASCADE)],
)
data class SegmentEntity(
    val downloadId: Long,
    val position: Int,
    val start: Long,
    val endByte: Long,
    val downloaded: Long,
) {
    fun toSegment() = Segment(position, start, endByte, downloaded)
}

@Entity(
    tableName = "headers",
    primaryKeys = [PARENT_ID, "name"],
    foreignKeys = [ForeignKey(DownloadEntity::class, ["id"], [PARENT_ID], onDelete = ForeignKey.CASCADE)],
)
data class HeaderEntity(val downloadId: Long, val name: String, val value: String)

data class DownloadWithSegments(
    @Embedded val download: DownloadEntity,
    @Relation(parentColumn = "id", entityColumn = PARENT_ID) val segments: List<SegmentEntity>,
)

@Dao
abstract class DownloadDao {
    @Transaction
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    abstract fun observeAll(): Flow<List<DownloadWithSegments>>

    /** Berubah hanya saat antrean berubah, bukan setiap progres. */
    @Query("SELECT id || ':' || status FROM downloads WHERE status IN ('QUEUED','RUNNING') ORDER BY createdAt")
    abstract fun observeQueueKeys(): Flow<List<String>>

    @Query("SELECT * FROM downloads WHERE status = :status ORDER BY createdAt")
    abstract suspend fun byStatus(status: DownloadStatus): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE id = :id")
    abstract suspend fun get(id: Long): DownloadEntity?

    @Query("SELECT * FROM segments WHERE downloadId = :id ORDER BY position")
    abstract suspend fun segments(id: Long): List<SegmentEntity>

    @Query("SELECT * FROM headers WHERE downloadId = :id")
    abstract suspend fun headers(id: Long): List<HeaderEntity>

    @Insert
    abstract suspend fun insert(download: DownloadEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertHeaders(headers: List<HeaderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertSegments(segments: List<SegmentEntity>)

    @Query("DELETE FROM segments WHERE downloadId = :id")
    abstract suspend fun clearSegments(id: Long)

    @Query("UPDATE downloads SET downloaded = :downloaded WHERE id = :id")
    abstract suspend fun setDownloaded(id: Long, downloaded: Long)

    @Transaction
    open suspend fun saveSegments(id: Long, segments: List<Segment>) {
        clearSegments(id)
        insertSegments(segments.map { SegmentEntity(id, it.index, it.start, it.end, it.downloaded) })
        setDownloaded(id, segments.sumOf { it.downloaded })
    }

    @Query(
        "UPDATE downloads SET fileName = :fileName, mime = :mime, total = :total, " +
            "etag = :etag, lastModified = :lastModified WHERE id = :id",
    )
    abstract suspend fun setRemoteInfo(
        id: Long, fileName: String, mime: String?, total: Long, etag: String?, lastModified: String?,
    )

    /** Pembaruan bersyarat: tidak menimpa status yang sudah diubah pengguna. */
    @Query("UPDATE downloads SET status = :to, error = :error WHERE id = :id AND status = :from")
    abstract suspend fun move(id: Long, from: DownloadStatus, to: DownloadStatus, error: String? = null): Int

    @Query(
        "UPDATE downloads SET status = 'COMPLETED', error = NULL, completedAt = :at, outputUri = :uri, " +
            "fileName = :fileName, actualSha256 = :sha, total = :size, downloaded = :size " +
            "WHERE id = :id AND status = 'RUNNING'",
    )
    abstract suspend fun complete(id: Long, at: Long, uri: String, fileName: String, sha: String?, size: Long): Int

    @Query("UPDATE downloads SET status = 'QUEUED', error = NULL WHERE status = 'RUNNING'")
    abstract suspend fun requeueInterrupted()

    @Query("DELETE FROM downloads WHERE id = :id")
    abstract suspend fun delete(id: Long)
}

@Database(entities = [DownloadEntity::class, SegmentEntity::class, HeaderEntity::class], version = 1, exportSchema = false)
abstract class FluxboxDatabase : RoomDatabase() {
    abstract fun downloads(): DownloadDao
}

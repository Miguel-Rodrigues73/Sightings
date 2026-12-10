package pt.sightings.core.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Local cache of sightings. The UI only ever reads from here (offline-first). */
@Entity(tableName = "sightings")
data class SightingEntity(
    @PrimaryKey val id: Long,
    val authorId: Long,
    val authorUsername: String,
    val title: String,
    val description: String,
    val category: String,
    val source: String,
    val photoUrl: String,
    val thumbUrl: String,
    val latitude: Double?,
    val longitude: Double?,
    val headingDeg: Double?,
    val lightLux: Double?,
    val pressureHpa: Double?,
    val takenAt: Long,
    val createdAt: Long,
    val viewCount: Int,
    val commentCount: Int,
    val likeCount: Int,
    val ratingCount: Int,
    val ratingAvg: Double,
    val popularity: Int,
    val audioUrl: String? = null,
)

/** Order of the server-ranked "For you" / "Popular" feed, which can't be recomputed locally. */
@Entity(tableName = "for_you_feed")
data class ForYouEntryEntity(
    @PrimaryKey val position: Int,
    val sightingId: Long,
)

@Dao
abstract class SightingDao {

    /** Same filters and orderings as GET /api/sightings, so offline results match online ones. */
    @Query(
        """
        SELECT * FROM sightings
        WHERE (:category IS NULL OR category = :category)
          AND (:query = '' OR title LIKE '%' || :query || '%'
               OR description LIKE '%' || :query || '%'
               OR authorUsername LIKE '%' || :query || '%')
        ORDER BY
          CASE WHEN :sort = 'recent' THEN createdAt END DESC,
          CASE WHEN :sort = 'popular' THEN popularity END DESC,
          CASE WHEN :sort = 'rating' THEN ratingAvg END DESC,
          CASE WHEN :sort = 'views' THEN viewCount END DESC,
          CASE WHEN :sort = 'interactions' THEN commentCount + likeCount + ratingCount END DESC,
          createdAt DESC
        LIMIT :limit
        """,
    )
    abstract fun observeExplore(query: String, category: String?, sort: String, limit: Int): Flow<List<SightingEntity>>

    /**
     * Closest first, same rule as the server's sort=nearby: squared equirectangular distance,
     * with [lngScale] = cos(your latitude). Sightings without a location are left out.
     */
    @Query(
        """
        SELECT * FROM sightings
        WHERE latitude IS NOT NULL AND longitude IS NOT NULL
          AND (:category IS NULL OR category = :category)
          AND (:query = '' OR title LIKE '%' || :query || '%'
               OR description LIKE '%' || :query || '%'
               OR authorUsername LIKE '%' || :query || '%')
        ORDER BY (latitude - :lat) * (latitude - :lat)
               + ((longitude - :lng) * :lngScale) * ((longitude - :lng) * :lngScale) ASC,
          createdAt DESC
        LIMIT :limit
        """,
    )
    abstract fun observeNearby(
        query: String,
        category: String?,
        lat: Double,
        lng: Double,
        lngScale: Double,
        limit: Int,
    ): Flow<List<SightingEntity>>

    /**
     * The map's pins: located sightings inside the box (which may cross the 180° meridian when
     * west > east), most popular first, like the server's /sightings/area.
     */
    @Query(
        """
        SELECT * FROM sightings
        WHERE latitude IS NOT NULL AND longitude IS NOT NULL
          AND latitude BETWEEN :south AND :north
          AND ((:west <= :east AND longitude BETWEEN :west AND :east)
               OR (:west > :east AND (longitude >= :west OR longitude <= :east)))
          AND (:category IS NULL OR category = :category)
        ORDER BY popularity DESC, createdAt DESC
        LIMIT :limit
        """,
    )
    abstract fun observeInArea(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        category: String?,
        limit: Int,
    ): Flow<List<SightingEntity>>

    @Query(
        """
        SELECT s.* FROM for_you_feed f
        INNER JOIN sightings s ON s.id = f.sightingId
        ORDER BY f.position
        """,
    )
    abstract fun observeForYou(): Flow<List<SightingEntity>>

    @Query("SELECT * FROM sightings WHERE authorId = :authorId ORDER BY createdAt DESC")
    abstract fun observeByAuthor(authorId: Long): Flow<List<SightingEntity>>

    @Query("SELECT * FROM sightings WHERE id = :id")
    abstract fun observe(id: Long): Flow<SightingEntity?>

    @Query("SELECT * FROM sightings WHERE id IN (:ids)")
    abstract fun observeByIds(ids: List<Long>): Flow<List<SightingEntity>>

    @Query("SELECT id FROM sightings WHERE id IN (:ids)")
    abstract suspend fun cachedIds(ids: List<Long>): List<Long>

    @Upsert
    abstract suspend fun upsertAll(items: List<SightingEntity>)

    @Query("DELETE FROM sightings WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM for_you_feed")
    abstract suspend fun clearForYou()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertForYou(entries: List<ForYouEntryEntity>)

    @Transaction
    open suspend fun replaceForYou(items: List<SightingEntity>) {
        upsertAll(items)
        clearForYou()
        insertForYou(items.mapIndexed { index, item -> ForYouEntryEntity(index, item.id) })
    }
}

/**
 * Sightings captured on this device that are not on the server yet (offline-first publishing).
 * Unlike the cache above, this is user data that exists nowhere else.
 */
@Entity(tableName = "pending_uploads")
data class PendingUploadEntity(
    @androidx.room.PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String,
    val category: String,
    val source: String,
    /** Private copy of the photo in the app's files directory. */
    val photoPath: String,
    val latitude: Double?,
    val longitude: Double?,
    val headingDeg: Double?,
    val lightLux: Double?,
    val pressureHpa: Double?,
    val takenAt: Long,
    val createdAt: Long,
    /** QUEUED, UPLOADING or FAILED (rejected by the server; needs the user's attention). */
    val state: String,
    val attempts: Int = 0,
    val lastError: String? = null,
    /** Private copy of the recorded sound, if any. */
    val audioPath: String? = null,
)

@Dao
interface UploadDao {
    @Insert
    suspend fun insert(upload: PendingUploadEntity): Long

    @Query("SELECT * FROM pending_uploads ORDER BY createdAt")
    fun observeAll(): Flow<List<PendingUploadEntity>>

    @Query("SELECT * FROM pending_uploads WHERE state != 'FAILED' ORDER BY createdAt")
    suspend fun uploadable(): List<PendingUploadEntity>

    @Query("SELECT * FROM pending_uploads WHERE id = :id")
    suspend fun get(id: Long): PendingUploadEntity?

    @Query("UPDATE pending_uploads SET state = :state, attempts = attempts + :addAttempt, lastError = :error WHERE id = :id")
    suspend fun setState(id: Long, state: String, addAttempt: Int, error: String?)

    /** After a crash mid-upload, "UPLOADING" rows must be retried. */
    @Query("UPDATE pending_uploads SET state = 'QUEUED' WHERE state = 'UPLOADING'")
    suspend fun resetInterrupted()

    @Query("DELETE FROM pending_uploads WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [SightingEntity::class, ForYouEntryEntity::class, PendingUploadEntity::class],
    version = 3,
    exportSchema = true,
    // v2 added the pending_uploads table, v3 the optional sound columns. Room generates each
    // migration from the exported schemas (core/data/schemas), so cached data survives updates.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class SightingsDatabase : RoomDatabase() {
    abstract fun sightingDao(): SightingDao
    abstract fun uploadDao(): UploadDao

    companion object {
        fun build(context: Context): SightingsDatabase =
            Room.databaseBuilder(context.applicationContext, SightingsDatabase::class.java, "sightings.db")
                // Schema changes are migrated (see autoMigrations), never wiped: the
                // pending_uploads table holds photos that exist nowhere else yet.
                .build()
    }
}

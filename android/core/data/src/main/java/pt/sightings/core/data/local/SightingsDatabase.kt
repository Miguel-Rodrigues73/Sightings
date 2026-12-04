package pt.sightings.core.data.local

import android.content.Context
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

@Database(
    entities = [SightingEntity::class, ForYouEntryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class SightingsDatabase : RoomDatabase() {
    abstract fun sightingDao(): SightingDao

    companion object {
        fun build(context: Context): SightingsDatabase =
            Room.databaseBuilder(context.applicationContext, SightingsDatabase::class.java, "sightings.db")
                // This database is a cache of server data, so wiping it on a schema change
                // loses nothing that can't be downloaded again. Queued uploads will live in a
                // separate table with a real Migration.
                .fallbackToDestructiveMigration()
                .build()
    }
}

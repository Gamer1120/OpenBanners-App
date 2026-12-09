package org.openbanners.app.data.db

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
import kotlinx.coroutines.flow.Flow

/** A banner as last seen: list data always, the full detail (missions) once it was opened. */
@Entity(tableName = "banners")
data class CachedBanner(
    @PrimaryKey val id: String,
    val summaryJson: String,
    val detailJson: String?,
    val listType: String?,
    val updatedAt: Long,
    val detailUpdatedAt: Long?,
    val lastOpenedAt: Long?,
)

/** The ids of one result page (a list, a search, near you…) so it shows offline and instantly. */
@Entity(tableName = "queries")
data class CachedQuery(
    @PrimaryKey val qkey: String,
    val idsJson: String,
    val updatedAt: Long,
)

@Dao
interface CacheDao {
    @Query("SELECT * FROM banners WHERE id = :id")
    suspend fun banner(id: String): CachedBanner?

    @Query("SELECT * FROM banners WHERE id = :id")
    fun observeBanner(id: String): Flow<CachedBanner?>

    @Query("SELECT * FROM banners WHERE id IN (:ids)")
    suspend fun banners(ids: List<String>): List<CachedBanner>

    @Query("SELECT * FROM banners WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<CachedBanner>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putBanners(banners: List<CachedBanner>)

    @Query("UPDATE banners SET listType = :listType WHERE id = :id")
    suspend fun setListType(id: String, listType: String?)

    @Query("SELECT * FROM queries WHERE qkey = :key")
    suspend fun query(key: String): CachedQuery?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putQuery(query: CachedQuery)

    @Query("DELETE FROM queries WHERE qkey LIKE '%' || :part || '%'")
    suspend fun deleteQueries(part: String)

    @Query("UPDATE banners SET listType = NULL")
    suspend fun clearListTypes()

    @Query("SELECT COUNT(*) FROM banners WHERE detailJson IS NOT NULL")
    fun savedDetailCount(): Flow<Int>
}

@Database(entities = [CachedBanner::class, CachedQuery::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cache(): CacheDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "openbanners-cache.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}

package com.maxstream.tv.data

import androidx.paging.PagingSource
import androidx.room.*
import androidx.room.migration.Migration
import com.maxstream.tv.core.*
import kotlinx.coroutines.flow.Flow

data class CategoryCount(val id: String, val count: Int)

@Dao
interface CatalogDao {
    @Query("SELECT * FROM subscriptions ORDER BY name") fun subscriptions(): Flow<List<Subscription>>
    @Query("SELECT * FROM subscriptions WHERE id=:id") suspend fun subscription(id: String): Subscription?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveSubscription(value: Subscription)
    @Query("DELETE FROM subscriptions WHERE id=:id") suspend fun deleteSubscription(id: String)
    @Query("DELETE FROM media WHERE subscriptionId=:id") suspend fun deleteMedia(id: String)
    @Query("DELETE FROM categories WHERE subscriptionId=:id") suspend fun deleteCategories(id: String)
    @Query("DELETE FROM metadata WHERE subscriptionId=:id") suspend fun deleteMetadata(id: String)
    // Categories are inserted in the provider response order; rowid preserves that order.
    @Query("SELECT * FROM categories WHERE subscriptionId=:subscriptionId AND kind=:kind ORDER BY rowid")
    fun categories(subscriptionId: String, kind: String): Flow<List<Category>>
    @Query("SELECT categoryId AS id, COUNT(*) AS count FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind GROUP BY categoryId")
    fun categoryCounts(subscriptionId: String, kind: String): Flow<List<CategoryCount>>
    @Query("SELECT COUNT(*) FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind AND favorite=1")
    fun favoriteCount(subscriptionId: String, kind: String): Flow<Int>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun replaceCategories(value: List<Category>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMedia(value: List<MediaEntry>)
    /** Updates metadata in place; unlike REPLACE this preserves SQLite rowid/provider order. */
    @Update suspend fun updateMedia(value: MediaEntry)
    @Query("SELECT * FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind ORDER BY providerOrder, rowid")
    suspend fun entries(subscriptionId: String, kind: String): List<MediaEntry>
    @Query("SELECT * FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind AND tmdbId=:tmdbId LIMIT 1")
    suspend fun byTmdbId(subscriptionId: String, kind: String, tmdbId: Int): MediaEntry?
    @Query("SELECT * FROM media WHERE subscriptionId=:subscriptionId AND kind IN ('VOD','SERIES') ORDER BY updatedAt DESC, rowid LIMIT 10")
    suspend fun featured(subscriptionId: String): List<MediaEntry>
    @Query("SELECT * FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind AND id=:id")
    suspend fun media(subscriptionId: String, kind: String, id: String): MediaEntry?
    @Query("""SELECT * FROM media WHERE subscriptionId=:subscriptionId
        AND (:kind='ALL' OR kind=:kind)
        AND (:categoryId IS NULL OR categoryId=:categoryId)
        AND title LIKE '%' || :query || '%'
        AND (:favoritesOnly=0 OR favorite=1)
        AND (kind || ':' || categoryId) NOT IN (:hidden)
        ORDER BY providerOrder, rowid""")
    fun paging(subscriptionId: String, kind: String, categoryId: String?, query: String,
        favoritesOnly: Boolean, hidden: List<String>): PagingSource<Int, MediaEntry>
    @Query("""SELECT * FROM media WHERE subscriptionId=:subscriptionId
        AND (:kind='ALL' OR kind=:kind)
        AND (:categoryId IS NULL OR categoryId=:categoryId)
        AND title LIKE '%' || :query || '%'
        AND (:favoritesOnly=0 OR favorite=1)
        AND (kind || ':' || categoryId) NOT IN (:hidden)
        ORDER BY updatedAt DESC, providerOrder, rowid""")
    fun pagingAdded(subscriptionId: String, kind: String, categoryId: String?, query: String,
        favoritesOnly: Boolean, hidden: List<String>): PagingSource<Int, MediaEntry>
    @Query("""SELECT * FROM media WHERE subscriptionId=:subscriptionId
        AND (:kind='ALL' OR kind=:kind)
        AND (:categoryId IS NULL OR categoryId=:categoryId)
        AND title LIKE '%' || :query || '%'
        AND (:favoritesOnly=0 OR favorite=1)
        AND (kind || ':' || categoryId) NOT IN (:hidden)
        ORDER BY title COLLATE NOCASE ASC, providerOrder, rowid""")
    fun pagingAlpha(subscriptionId: String, kind: String, categoryId: String?, query: String,
        favoritesOnly: Boolean, hidden: List<String>): PagingSource<Int, MediaEntry>
    @Query("""SELECT * FROM media WHERE subscriptionId=:subscriptionId
        AND (:kind='ALL' OR kind=:kind)
        AND (:categoryId IS NULL OR categoryId=:categoryId)
        AND title LIKE '%' || :query || '%'
        AND (:favoritesOnly=0 OR favorite=1)
        AND (kind || ':' || categoryId) NOT IN (:hidden)
        ORDER BY rating DESC, providerOrder, rowid""")
    fun pagingRating(subscriptionId: String, kind: String, categoryId: String?, query: String,
        favoritesOnly: Boolean, hidden: List<String>): PagingSource<Int, MediaEntry>
    @Query("""SELECT * FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind
        AND (:categoryId IS NULL OR categoryId=:categoryId) AND (kind || ':' || categoryId) NOT IN (:hidden)
        ORDER BY updatedAt DESC, providerOrder DESC, rowid DESC LIMIT 50""")
    fun recent(subscriptionId: String, kind: String, categoryId: String?, hidden: List<String>): PagingSource<Int, MediaEntry>
    @Query("""SELECT * FROM media WHERE subscriptionId=:subscriptionId AND kind=:kind AND id IN (:ids)
        ORDER BY rowid""")
    fun continueWatching(subscriptionId: String, kind: String, ids: List<String>): PagingSource<Int, MediaEntry>
    @Query("UPDATE media SET favorite=:value WHERE subscriptionId=:subscriptionId AND kind=:kind AND id=:id")
    suspend fun favorite(subscriptionId: String, kind: String, id: String, value: Boolean)
    @Query("SELECT * FROM metadata WHERE subscriptionId=:subscriptionId AND kind=:kind AND id=:id AND language=:language")
    suspend fun metadata(subscriptionId: String, kind: String, id: String, language: String): MetadataCache?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveMetadata(value: MetadataCache)
}

@Database(entities = [Subscription::class, Category::class, MediaEntry::class, MetadataCache::class], version = 3, exportSchema = true)
abstract class AppDatabase : RoomDatabase() { abstract fun catalog(): CatalogDao }

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE media ADD COLUMN providerOrder INTEGER NOT NULL DEFAULT 0")
        // Preserve the best available legacy insertion order until the next provider refresh.
        db.execSQL("UPDATE media SET providerOrder = rowid")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS index_media_subscriptionId_kind_providerOrder ON media(subscriptionId, kind, providerOrder)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_media_subscriptionId_kind_updatedAt ON media(subscriptionId, kind, updatedAt)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_media_subscriptionId_kind_title ON media(subscriptionId, kind, title)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_media_subscriptionId_kind_tmdbId ON media(subscriptionId, kind, tmdbId)")
    }
}

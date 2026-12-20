package com.example.data.local

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Strictly local, anonymized structured market insight record (never stores raw post text,
 * author names, URLs, or screenshots).
 *
 * - Primary key [fingerprintHash] enforces strict deduplication.
 * - Composite indices accelerate 7 / 30 / 90 / 180-day trend & opportunity queries.
 * - [embeddingBlob] stores the compact INT8-quantized 384-dim semantic vector (~388 bytes)
 *   for fast retrospective re-classification when new custom categories are added.
 */
@Entity(
    tableName = "market_insight_records",
    indices = [
        Index(value = ["analyzedAtMs"], name = "idx_insights_analyzed_at"),
        Index(value = ["categoryId", "analyzedAtMs"], name = "idx_insights_cat_time"),
        Index(value = ["intentName", "analyzedAtMs"], name = "idx_insights_intent_time"),
        Index(value = ["topicLocation", "analyzedAtMs"], name = "idx_insights_loc_time")
    ]
)
data class MarketInsightRecordEntity(
    @PrimaryKey val fingerprintHash: Long,
    val analyzedAtMs: Long,
    val dayKey: String,
    val categoryId: String,
    val categoryLabel: String,
    val subTopicLabel: String,
    val intentName: String,
    val sentimentName: String,
    val painPointTag: String?,
    val extractedEntity: String?,
    val extractedPurpose: String?,
    val budgetAmountEgp: Int?,
    val topicLocation: String?,
    val sourceLocation: String?,
    val explicitAudienceCueName: String?,
    val wasFiltered: Boolean,
    val discoveredClusterId: String?,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val embeddingBlob: ByteArray? = null,
    val modelVersion: String = "legacy-v2",
    val embeddingDim: Int = 384,
    val similarityScore: Float = 0f,
    val analysisMethod: String = "HYBRID",
    val duplicateCount: Int = 1
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MarketInsightRecordEntity) return false
        return fingerprintHash == other.fingerprintHash &&
            analyzedAtMs == other.analyzedAtMs &&
            dayKey == other.dayKey &&
            categoryId == other.categoryId &&
            categoryLabel == other.categoryLabel &&
            subTopicLabel == other.subTopicLabel &&
            intentName == other.intentName &&
            sentimentName == other.sentimentName &&
            painPointTag == other.painPointTag &&
            extractedEntity == other.extractedEntity &&
            extractedPurpose == other.extractedPurpose &&
            budgetAmountEgp == other.budgetAmountEgp &&
            topicLocation == other.topicLocation &&
            sourceLocation == other.sourceLocation &&
            explicitAudienceCueName == other.explicitAudienceCueName &&
            wasFiltered == other.wasFiltered &&
            discoveredClusterId == other.discoveredClusterId &&
            embeddingBlob.contentEquals(other.embeddingBlob) &&
            modelVersion == other.modelVersion &&
            embeddingDim == other.embeddingDim &&
            similarityScore == other.similarityScore &&
            analysisMethod == other.analysisMethod &&
            duplicateCount == other.duplicateCount
    }

    override fun hashCode(): Int {
        var result = fingerprintHash.hashCode()
        result = 31 * result + analyzedAtMs.hashCode()
        result = 31 * result + categoryId.hashCode()
        result = 31 * result + intentName.hashCode()
        result = 31 * result + modelVersion.hashCode()
        result = 31 * result + duplicateCount
        result = 31 * result + (embeddingBlob?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * Emerging semantic cluster tracked by local Incremental Clustering.
 */
@Entity(tableName = "discovered_clusters")
data class DiscoveredClusterEntity(
    @PrimaryKey val clusterId: String,
    val suggestedTitle: String,
    val centroidCsv: String,
    val sampleKeywordsCsv: String,
    val uniquePostCount: Int,
    val demandPostCount: Int,
    val statusName: String,
    val firstSeenAtMs: Long,
    val lastSeenAtMs: Long,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val centroidBlob: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DiscoveredClusterEntity) return false
        return clusterId == other.clusterId &&
            suggestedTitle == other.suggestedTitle &&
            centroidCsv == other.centroidCsv &&
            sampleKeywordsCsv == other.sampleKeywordsCsv &&
            uniquePostCount == other.uniquePostCount &&
            demandPostCount == other.demandPostCount &&
            statusName == other.statusName &&
            firstSeenAtMs == other.firstSeenAtMs &&
            lastSeenAtMs == other.lastSeenAtMs &&
            centroidBlob.contentEquals(other.centroidBlob)
    }

    override fun hashCode(): Int {
        var result = clusterId.hashCode()
        result = 31 * result + uniquePostCount
        result = 31 * result + statusName.hashCode()
        result = 31 * result + (centroidBlob?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * Compact daily counter powering the native weekly browsed vs. filtered chart.
 */
@Entity(tableName = "daily_browsing_stats")
data class DailyBrowsingStatEntity(
    @PrimaryKey val dayKey: String,
    val uniqueBrowsedCount: Int,
    val filteredCount: Int,
    val updatedAtMs: Long
)

/**
 * Lightweight aggregate projection returned directly by SQLite for Privacy Diagnostics.
 */
data class DatabaseSummaryProjection(
    val totalRecords: Int,
    val vectorsCount: Int,
    val oldestAtMs: Long?,
    val newestAtMs: Long?
)

data class CategoryReassignment(
    val fingerprintHash: Long,
    val categoryId: String,
    val categoryLabel: String
)

@Dao
interface MarketIntelligenceDao {

    @Query("SELECT * FROM market_insight_records WHERE analyzedAtMs >= :sinceMs ORDER BY analyzedAtMs DESC")
    fun observeRecordsSince(sinceMs: Long): Flow<List<MarketInsightRecordEntity>>

    @Query("SELECT * FROM market_insight_records ORDER BY analyzedAtMs DESC")
    suspend fun getAllRecordsOnce(): List<MarketInsightRecordEntity>

    @Query("SELECT * FROM market_insight_records WHERE embeddingBlob IS NOT NULL")
    suspend fun getAllRecordsWithVectorsOnce(): List<MarketInsightRecordEntity>

    @Query(
        """
        SELECT COUNT(*) AS totalRecords,
               COALESCE(SUM(CASE WHEN embeddingBlob IS NOT NULL THEN 1 ELSE 0 END), 0) AS vectorsCount,
               MIN(analyzedAtMs) AS oldestAtMs,
               MAX(analyzedAtMs) AS newestAtMs
        FROM market_insight_records
        """
    )
    fun observeDatabaseSummary(): Flow<DatabaseSummaryProjection>

    @Query("SELECT COUNT(*) FROM discovered_clusters")
    fun observeClustersCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM daily_browsing_stats")
    fun observeDailyStatsCount(): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM market_insight_records WHERE fingerprintHash = :fingerprintHash)")
    suspend fun hasFingerprint(fingerprintHash: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertInsightIfNew(entity: MarketInsightRecordEntity): Long

    @Query("UPDATE market_insight_records SET duplicateCount = duplicateCount + 1 WHERE fingerprintHash = :fingerprintHash")
    suspend fun incrementDuplicateCount(fingerprintHash: Long)

    @Query("UPDATE market_insight_records SET categoryId = :categoryId, categoryLabel = :categoryLabel WHERE fingerprintHash = :fingerprintHash")
    suspend fun updateRecordCategory(fingerprintHash: Long, categoryId: String, categoryLabel: String)

    @Transaction
    suspend fun applyCategoryReassignments(updates: List<CategoryReassignment>) {
        for (u in updates) {
            updateRecordCategory(u.fingerprintHash, u.categoryId, u.categoryLabel)
        }
    }

    @Query("DELETE FROM market_insight_records WHERE analyzedAtMs < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long): Int

    @Query("DELETE FROM daily_browsing_stats WHERE dayKey < :cutoffDayKey")
    suspend fun pruneDailyStatsOlderThan(cutoffDayKey: String): Int

    @Query("SELECT * FROM discovered_clusters ORDER BY uniquePostCount DESC, lastSeenAtMs DESC")
    fun observeDiscoveredClusters(): Flow<List<DiscoveredClusterEntity>>

    @Query("SELECT * FROM discovered_clusters")
    suspend fun getAllDiscoveredClustersOnce(): List<DiscoveredClusterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDiscoveredCluster(entity: DiscoveredClusterEntity)

    @Query("UPDATE discovered_clusters SET statusName = :statusName, suggestedTitle = :title WHERE clusterId = :clusterId")
    suspend fun updateClusterStatus(clusterId: String, statusName: String, title: String)

    @Query("SELECT * FROM daily_browsing_stats ORDER BY dayKey DESC LIMIT 180")
    fun observeDailyStats(): Flow<List<DailyBrowsingStatEntity>>

    @Query("SELECT * FROM daily_browsing_stats WHERE dayKey = :dayKey LIMIT 1")
    suspend fun getDailyStat(dayKey: String): DailyBrowsingStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyStat(entity: DailyBrowsingStatEntity)

    @Query("DELETE FROM market_insight_records")
    suspend fun clearAllInsights()

    @Query("DELETE FROM discovered_clusters")
    suspend fun clearAllClusters()

    @Query("DELETE FROM daily_browsing_stats")
    suspend fun clearAllDailyStats()
}

@Database(
    entities = [
        MarketInsightRecordEntity::class,
        DiscoveredClusterEntity::class,
        DailyBrowsingStatEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class WaveMarketDatabase : RoomDatabase() {
    abstract fun marketIntelligenceDao(): MarketIntelligenceDao

    companion object {
        const val DB_NAME = "wave_market_intelligence.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE market_insight_records ADD COLUMN embeddingBlob BLOB")
                db.execSQL("ALTER TABLE discovered_clusters ADD COLUMN centroidBlob BLOB")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_insights_analyzed_at ON market_insight_records(analyzedAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_insights_cat_time ON market_insight_records(categoryId, analyzedAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_insights_intent_time ON market_insight_records(intentName, analyzedAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_insights_loc_time ON market_insight_records(topicLocation, analyzedAtMs)")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE market_insight_records ADD COLUMN modelVersion TEXT NOT NULL DEFAULT 'legacy-v2'")
                db.execSQL("ALTER TABLE market_insight_records ADD COLUMN embeddingDim INTEGER NOT NULL DEFAULT 384")
                db.execSQL("ALTER TABLE market_insight_records ADD COLUMN similarityScore REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE market_insight_records ADD COLUMN analysisMethod TEXT NOT NULL DEFAULT 'HYBRID'")
                db.execSQL("ALTER TABLE market_insight_records ADD COLUMN duplicateCount INTEGER NOT NULL DEFAULT 1")
            }
        }

        @Volatile
        private var instance: WaveMarketDatabase? = null

        fun getInstance(context: Context): WaveMarketDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WaveMarketDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

package com.aiinbox.core.database

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CapturedMessageDao {
    @Query("""SELECT * FROM captured_messages
        WHERE (:sourceType IS NULL OR sourceType = :sourceType)
        AND (:onlyIncomplete = 0 OR captureStatus != 'COMPLETE')
        AND (:query IS NULL OR instr(lower(coalesce(conversationLabel,'') || ' ' ||
            coalesce(sender,'') || ' ' || coalesce(body,'')), lower(:query)) > 0)
        ORDER BY receivedAtMillis DESC, id DESC""")
    fun observeMessages(sourceType: String?, onlyIncomplete: Boolean, query: String?): Flow<List<CapturedMessageEntity>>

    @Query(STATS)
    fun observeStats(): Flow<MessageStats>

    @Query(STATS)
    suspend fun getStats(): MessageStats

    @Query("""SELECT * FROM captured_messages WHERE dedupeFingerprint = :fingerprint
        AND receivedAtMillis >= :sinceMillis ORDER BY receivedAtMillis DESC, id DESC""")
    suspend fun findRecentByFingerprint(fingerprint: String, sinceMillis: Long): List<CapturedMessageEntity>

    @Insert
    suspend fun insert(entity: CapturedMessageEntity): Long

    @Query("""UPDATE captured_messages SET duplicateCount = duplicateCount + 1,
        lastSeenAtMillis = :lastSeenAtMillis WHERE id = :id""")
    suspend fun markDuplicate(id: Long, lastSeenAtMillis: Long)

    @Query("SELECT * FROM captured_messages ORDER BY receivedAtMillis DESC, id DESC")
    suspend fun getAllSnapshot(): List<CapturedMessageEntity>

    @Query("DELETE FROM captured_messages")
    suspend fun deleteAll()
}

private const val STATS = """SELECT COUNT(*) AS totalCount,
    COALESCE(SUM(duplicateCount),0) AS totalDuplicates,
    COUNT(CASE WHEN sourceType = 'WECHAT' THEN 1 END) AS wechatCount,
    COUNT(CASE WHEN sourceType = 'WECOM' THEN 1 END) AS wecomCount,
    COUNT(CASE WHEN captureStatus != 'COMPLETE' THEN 1 END) AS incompleteCount
    FROM captured_messages"""

@Dao
interface ListenerEventDao {
    @Query("SELECT * FROM listener_events ORDER BY createdAtMillis DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<ListenerEventEntity>>

    @Insert
    suspend fun insert(entity: ListenerEventEntity): Long

    @Query("""DELETE FROM listener_events WHERE id NOT IN
        (SELECT id FROM listener_events ORDER BY createdAtMillis DESC, id DESC LIMIT :keep)""")
    suspend fun trimToLatest(keep: Int = 1000)

    @Query("SELECT * FROM listener_events ORDER BY createdAtMillis DESC, id DESC LIMIT :limit")
    suspend fun getRecentSnapshot(limit: Int = 500): List<ListenerEventEntity>

    @Query("DELETE FROM listener_events")
    suspend fun deleteAll()
}

@Database(entities = [CapturedMessageEntity::class, ListenerEventEntity::class, ChatRuleEntity::class,
    KeywordRuleEntity::class, MessageAnalysisEntity::class, AiUsageLogEntity::class,
    TodoEntity::class, DailyBriefingEntity::class, UserCorrectionEntity::class],
    version = 4, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun workflow(): WorkflowDao
    abstract fun analysis(): AnalysisDao
    abstract fun messages(): CapturedMessageDao
    abstract fun events(): ListenerEventDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "inbox.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build().also { instance = it }
        }
    }
}

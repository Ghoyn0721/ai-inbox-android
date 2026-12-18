package com.aiinbox.core.database

import androidx.room.*
import kotlinx.coroutines.flow.Flow

private const val ACTIVE = """SELECT * FROM todos WHERE status IN ('OPEN','SNOOZED')
    ORDER BY deadlineAtMillis IS NULL, deadlineAtMillis, priority, id DESC"""
private const val CORRECTIONS = "SELECT * FROM user_corrections ORDER BY createdAtMillis DESC, id DESC LIMIT :limit"

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM todos WHERE syncId = :syncId")
    suspend fun findTodoBySyncId(syncId: String): TodoEntity?

    @Query("UPDATE todos SET syncId = :syncId WHERE id = :id AND syncId IS NULL")
    suspend fun assignTodoSyncId(id: Long, syncId: String)

    @Query("SELECT * FROM todos WHERE updatedAtMillis >= :since AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun modifiedTodos(since: Long, afterId: Long, limit: Int): List<TodoEntity>

    @Query("SELECT * FROM daily_briefings WHERE updatedAtMillis >= :since AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun modifiedBriefings(since: Long, afterId: Long, limit: Int): List<DailyBriefingEntity>

    @Query("""SELECT t.* FROM todos t INNER JOIN captured_messages m ON t.sourceMessageId = m.id
        WHERE t.status IN ('OPEN','SNOOZED') AND m.sourceType = :sourceType
        AND m.conversationLabel = :conversationLabel AND t.createdAtMillis >= :sinceMillis
        ORDER BY t.updatedAtMillis DESC LIMIT 5""")
    suspend fun findRecentActiveTodosByConversation(sourceType: String, conversationLabel: String,
        sinceMillis: Long): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE status = :status ORDER BY updatedAtMillis DESC, id DESC")
    fun observeTodosByStatus(status: String): Flow<List<TodoEntity>>

    @Query(ACTIVE)
    fun observeActiveTodos(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE id = :id")
    suspend fun findTodoById(id: Long): TodoEntity?

    @Query("SELECT * FROM todos WHERE sourceMessageId = :sourceMessageId")
    suspend fun findTodoBySourceMessageId(sourceMessageId: Long): TodoEntity?

    @Upsert
    suspend fun upsertTodo(todo: TodoEntity): Long

    @Query("UPDATE todos SET status='DONE', snoozedUntilMillis=NULL, updatedAtMillis=MAX(updatedAtMillis + 1, :now) WHERE id=:id")
    suspend fun markDone(id: Long, now: Long)

    @Query("""UPDATE todos SET status='OPEN', snoozedUntilMillis=NULL, lastRemindedAtMillis=NULL,
        remindCount=0, updatedAtMillis=MAX(updatedAtMillis + 1, :now) WHERE id=:id""")
    suspend fun reopen(id: Long, now: Long)

    @Query("UPDATE todos SET status='SNOOZED', snoozedUntilMillis=:untilMillis, updatedAtMillis=MAX(updatedAtMillis + 1, :now) WHERE id=:id AND status!='DONE'")
    suspend fun snooze(id: Long, untilMillis: Long, now: Long)

    @Query("""UPDATE todos SET status='OPEN', snoozedUntilMillis=NULL, updatedAtMillis=MAX(updatedAtMillis + 1, :now)
        WHERE status='SNOOZED' AND snoozedUntilMillis <= :now""")
    suspend fun wakeSnoozed(now: Long): Int

    @Query("""UPDATE todos SET lastRemindedAtMillis=:now, remindCount=remindCount+1
        WHERE id=:id AND status='OPEN'""")
    suspend fun markReminded(id: Long, now: Long)

    @Query("DELETE FROM todos WHERE id=:id")
    suspend fun deleteTodo(id: Long)

    @Query("SELECT COUNT(*) FROM todos WHERE status='OPEN'")
    suspend fun countOpen(): Int

    @Query(ACTIVE)
    suspend fun getOpenOrSnoozedSnapshot(): List<TodoEntity>

    @Query("DELETE FROM todos")
    suspend fun clearTodos()

    @Query("SELECT * FROM daily_briefings ORDER BY briefingDate DESC LIMIT 1")
    fun observeLatestBriefing(): Flow<DailyBriefingEntity?>

    @Query("SELECT * FROM daily_briefings ORDER BY briefingDate DESC LIMIT :limit")
    fun observeRecentBriefings(limit: Int = 30): Flow<List<DailyBriefingEntity>>

    @Query("SELECT * FROM daily_briefings WHERE briefingDate=:date")
    suspend fun findBriefingByDate(date: String): DailyBriefingEntity?

    @Upsert
    suspend fun saveBriefing(entity: DailyBriefingEntity): Long

    @Transaction
    suspend fun upsertBriefing(entity: DailyBriefingEntity): Long {
        val id = findBriefingByDate(entity.briefingDate)?.id ?: return saveBriefing(entity)
        saveBriefing(entity.copy(id = id))
        return id
    }

    @Query("DELETE FROM daily_briefings")
    suspend fun clearBriefings()

    @Query(CORRECTIONS)
    fun observeRecentCorrections(limit: Int = 100): Flow<List<UserCorrectionEntity>>

    @Query(CORRECTIONS)
    suspend fun getRecentCorrectionsSnapshot(limit: Int = 8): List<UserCorrectionEntity>

    @Insert
    suspend fun insertCorrection(entity: UserCorrectionEntity): Long

    @Query("DELETE FROM user_corrections WHERE id=:id")
    suspend fun deleteCorrection(id: Long)

    @Query("DELETE FROM user_corrections")
    suspend fun clearCorrections()

    @Query("""SELECT m.*, a.* FROM captured_messages m LEFT JOIN message_analyses a ON m.id=a.messageId
        WHERE m.receivedAtMillis >= :sinceMillis ORDER BY m.receivedAtMillis DESC, m.id DESC""")
    suspend fun findMessagesSinceWithAnalysis(sinceMillis: Long): List<MessageWithAnalysis>

    @Query("UPDATE message_analyses SET priority=:priority, reason=:reason WHERE messageId=:messageId")
    suspend fun overrideAnalysisPriority(messageId: Long, priority: String, reason: String)
}

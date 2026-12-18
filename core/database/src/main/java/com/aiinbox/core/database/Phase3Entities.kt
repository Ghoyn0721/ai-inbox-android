package com.aiinbox.core.database

import androidx.room.*

@Entity(tableName = "todos",
    foreignKeys = [ForeignKey(entity = CapturedMessageEntity::class, parentColumns = ["id"],
        childColumns = ["sourceMessageId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index(value = ["sourceMessageId"], unique = true), Index("status"), Index("deadlineAtMillis"),
        Index(value = ["syncId"], unique = true)])
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceMessageId: Long? = null,
    val isManual: Boolean = false,
    val title: String,
    val priority: String = "P1",
    val status: String = "OPEN",
    val deadlineText: String? = null,
    val deadlineAtMillis: Long? = null,
    val snoozedUntilMillis: Long? = null,
    val lastRemindedAtMillis: Long? = null,
    val remindCount: Int = 0,
    val createdAtMillis: Long,
    val updatedAtMillis: Long = createdAtMillis,
    val syncId: String? = null
)

@Entity(tableName = "daily_briefings", indices = [Index(value = ["briefingDate"], unique = true)])
data class DailyBriefingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val briefingDate: String,
    val headline: String,
    val contentJson: String,
    val fromAi: Boolean,
    val generatedAtMillis: Long,
    @ColumnInfo(defaultValue = "0") val updatedAtMillis: Long = generatedAtMillis
)

@Entity(tableName = "user_corrections",
    foreignKeys = [ForeignKey(entity = CapturedMessageEntity::class, parentColumns = ["id"],
        childColumns = ["messageId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("messageId"), Index("createdAtMillis")])
data class UserCorrectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long?,
    val sourceType: String,
    val conversationLabel: String?,
    val previousPriority: String?,
    val newPriority: String,
    val note: String?,
    val createdAtMillis: Long
)

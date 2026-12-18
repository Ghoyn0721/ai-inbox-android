package com.aiinbox.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.aiinbox.core.contract.NormalizedMessage

@Entity(tableName = "captured_messages", indices = [
    Index("receivedAtMillis"), Index("sourceType"), Index("dedupeFingerprint"), Index("captureStatus"),
    Index(value = ["syncId"], unique = true)
])
data class CapturedMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceType: String,
    val packageName: String,
    val notificationKey: String,
    val notificationId: Int,
    val notificationTag: String?,
    val groupKey: String?,
    val chatType: String,
    val conversationLabel: String?,
    val groupName: String?,
    val sender: String?,
    val body: String?,
    val rawTitle: String?,
    val rawText: String?,
    val receivedAtMillis: Long,
    val sourceMessageTimeMillis: Long?,
    val foldedCount: Int?,
    val captureStatus: String,
    val contentKind: String,
    val parseNotes: String?,
    val diagnosticMetaJson: String,
    val dedupeFingerprint: String,
    val duplicateCount: Int = 0,
    val firstSeenAtMillis: Long,
    val lastSeenAtMillis: Long,
    val syncId: String? = null,
    @ColumnInfo(defaultValue = "'android'") val originPlatform: String = "android",
    val externalUrl: String? = null,
    @ColumnInfo(defaultValue = "0") val updatedAtMillis: Long = lastSeenAtMillis
)

internal fun NormalizedMessage.toEntity(fingerprint: String, now: Long) = CapturedMessageEntity(
    syncId = java.util.UUID.randomUUID().toString(),
    sourceType = sourceType.name,
    packageName = packageName,
    notificationKey = notificationKey,
    notificationId = notificationId,
    notificationTag = notificationTag,
    groupKey = groupKey,
    chatType = chatType.name,
    conversationLabel = conversationLabel,
    groupName = groupName,
    sender = sender,
    body = body,
    rawTitle = rawTitle,
    rawText = rawText,
    receivedAtMillis = receivedAtMillis,
    sourceMessageTimeMillis = sourceMessageTimeMillis,
    foldedCount = foldedCount,
    captureStatus = captureStatus.name,
    contentKind = contentKind.name,
    parseNotes = parseNotes,
    diagnosticMetaJson = diagnosticMetaJson,
    dedupeFingerprint = fingerprint,
    firstSeenAtMillis = now,
    lastSeenAtMillis = now
)

@Entity(tableName = "listener_events", indices = [Index("createdAtMillis")])
data class ListenerEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMillis: Long,
    val eventType: String,
    val packageName: String?,
    val summary: String,
    val detail: String?
)

data class MessageStats(
    val totalCount: Long = 0,
    val totalDuplicates: Long = 0,
    val wechatCount: Long = 0,
    val wecomCount: Long = 0,
    val incompleteCount: Long = 0
)

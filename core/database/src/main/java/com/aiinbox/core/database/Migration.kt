package com.aiinbox.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE chat_rules (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            value TEXT NOT NULL,
            action TEXT NOT NULL,
            target TEXT NOT NULL,
            sourceType TEXT,
            enabled INTEGER NOT NULL
        )""")
        db.execSQL("""CREATE TABLE keyword_rules (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            keyword TEXT NOT NULL,
            enabled INTEGER NOT NULL
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_keyword_rules_keyword ON keyword_rules (keyword)")
        db.execSQL("""CREATE TABLE message_analyses (
            messageId INTEGER PRIMARY KEY NOT NULL,
            contentFingerprint TEXT NOT NULL,
            status TEXT NOT NULL,
            createdAtMillis INTEGER NOT NULL,
            priority TEXT,
            summary TEXT,
            reason TEXT,
            actionRequired INTEGER NOT NULL,
            suggestedAction TEXT,
            deadline TEXT,
            originalQuote TEXT,
            confidence REAL,
            modelName TEXT,
            promptTokens INTEGER NOT NULL,
            completionTokens INTEGER NOT NULL,
            estimatedCostUsd REAL NOT NULL,
            isFallback INTEGER NOT NULL,
            fromCache INTEGER NOT NULL,
            errorMessage TEXT,
            alertNotifiedAtMillis INTEGER,
            FOREIGN KEY(messageId) REFERENCES captured_messages(id) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_message_analyses_messageId ON message_analyses (messageId)")
        db.execSQL("CREATE INDEX index_message_analyses_contentFingerprint ON message_analyses (contentFingerprint)")
        db.execSQL("CREATE INDEX index_message_analyses_priority ON message_analyses (priority)")
        db.execSQL("CREATE INDEX index_message_analyses_status ON message_analyses (status)")
        db.execSQL("""CREATE TABLE ai_usage_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            createdAtMillis INTEGER NOT NULL,
            dayKey TEXT NOT NULL,
            status TEXT NOT NULL,
            called INTEGER NOT NULL,
            error INTEGER NOT NULL,
            promptTokens INTEGER NOT NULL,
            completionTokens INTEGER NOT NULL,
            estimatedCostUsd REAL NOT NULL
        )""")
        db.execSQL("CREATE INDEX index_ai_usage_logs_createdAtMillis ON ai_usage_logs (createdAtMillis)")
        db.execSQL("CREATE INDEX index_ai_usage_logs_dayKey ON ai_usage_logs (dayKey)")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE todos (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            sourceMessageId INTEGER,
            isManual INTEGER NOT NULL,
            title TEXT NOT NULL,
            priority TEXT NOT NULL,
            status TEXT NOT NULL,
            deadlineText TEXT,
            deadlineAtMillis INTEGER,
            snoozedUntilMillis INTEGER,
            lastRemindedAtMillis INTEGER,
            remindCount INTEGER NOT NULL,
            createdAtMillis INTEGER NOT NULL,
            updatedAtMillis INTEGER NOT NULL,
            FOREIGN KEY(sourceMessageId) REFERENCES captured_messages(id) ON UPDATE NO ACTION ON DELETE SET NULL
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_todos_sourceMessageId ON todos (sourceMessageId)")
        db.execSQL("CREATE INDEX index_todos_status ON todos (status)")
        db.execSQL("CREATE INDEX index_todos_deadlineAtMillis ON todos (deadlineAtMillis)")
        db.execSQL("""CREATE TABLE daily_briefings (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            briefingDate TEXT NOT NULL,
            headline TEXT NOT NULL,
            contentJson TEXT NOT NULL,
            fromAi INTEGER NOT NULL,
            generatedAtMillis INTEGER NOT NULL
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_daily_briefings_briefingDate ON daily_briefings (briefingDate)")
        db.execSQL("""CREATE TABLE user_corrections (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            messageId INTEGER,
            sourceType TEXT NOT NULL,
            conversationLabel TEXT,
            previousPriority TEXT,
            newPriority TEXT NOT NULL,
            note TEXT,
            createdAtMillis INTEGER NOT NULL,
            FOREIGN KEY(messageId) REFERENCES captured_messages(id) ON UPDATE NO ACTION ON DELETE SET NULL
        )""")
        db.execSQL("CREATE INDEX index_user_corrections_messageId ON user_corrections (messageId)")
        db.execSQL("CREATE INDEX index_user_corrections_createdAtMillis ON user_corrections (createdAtMillis)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE captured_messages ADD COLUMN syncId TEXT")
        db.execSQL("ALTER TABLE captured_messages ADD COLUMN originPlatform TEXT NOT NULL DEFAULT 'android'")
        db.execSQL("ALTER TABLE captured_messages ADD COLUMN externalUrl TEXT")
        db.execSQL("ALTER TABLE captured_messages ADD COLUMN updatedAtMillis INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE captured_messages SET updatedAtMillis = lastSeenAtMillis")
        db.execSQL("CREATE UNIQUE INDEX index_captured_messages_syncId ON captured_messages(syncId)")
        db.execSQL("ALTER TABLE todos ADD COLUMN syncId TEXT")
        db.execSQL("CREATE UNIQUE INDEX index_todos_syncId ON todos(syncId)")
        db.execSQL("ALTER TABLE daily_briefings ADD COLUMN updatedAtMillis INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE daily_briefings SET updatedAtMillis = generatedAtMillis")
    }
}

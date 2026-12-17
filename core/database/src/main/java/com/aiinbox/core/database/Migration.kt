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

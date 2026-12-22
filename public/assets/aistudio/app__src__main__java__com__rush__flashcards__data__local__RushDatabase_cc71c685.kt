package com.rush.flashcards.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rush.flashcards.data.local.dao.*
import com.rush.flashcards.data.local.entity.*

@Database(
    entities = [
        CategoryEntity::class,
        DeckEntity::class,
        CardEntity::class,
        CardImageEntity::class,
        ReviewHistoryEntity::class,
        AppSettingsEntity::class,
        ActivityLogEntity::class,
        DiagnosticAssessmentEntity::class,
        DiagnosticQuestionResultEntity::class,
        DeckNoteEntity::class,
        CramSessionEntity::class,
        CramQuestionStateEntity::class,
        FsrsParameterSetEntity::class,
        SyncRecordStateEntity::class
    ],
    version = 15,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class RushDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun deckDao(): DeckDao
    abstract fun cardDao(): CardDao
    abstract fun cardImageDao(): CardImageDao
    abstract fun reviewHistoryDao(): ReviewHistoryDao
    abstract fun settingsDao(): SettingsDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun diagnosticDao(): DiagnosticDao
    abstract fun noteDao(): NoteDao
    abstract fun cramSessionDao(): CramSessionDao
    abstract fun fsrsParameterSetDao(): FsrsParameterSetDao
    abstract fun syncRecordStateDao(): SyncRecordStateDao

    companion object {
        @Volatile
        private var INSTANCE: RushDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE decks ADD COLUMN parentDeckId TEXT")
                db.execSQL("ALTER TABLE decks ADD COLUMN isMainDeck INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decks_parentDeckId ON decks(parentDeckId)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN cramDifficulty TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_cramDifficulty ON cards(cramDifficulty)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN cramReviewCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE cards ADD COLUMN lastCramStudiedAt INTEGER")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE decks ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE decks ADD COLUMN activityClearedAt INTEGER")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS activity_logs (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "type TEXT NOT NULL, " +
                        "itemName TEXT NOT NULL, " +
                        "deckId TEXT, " +
                        "deckPath TEXT, " +
                        "details TEXT NOT NULL DEFAULT '', " +
                        "timestamp INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_deck_deleted_sort ON cards(deckId, deletedAt, sortOrder, createdAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_deleted_status_due ON cards(deletedAt, status, dueAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_history_deleted_reviewed ON review_history(deletedAt, reviewedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_categories_deleted_name ON categories(deletedAt, name)")
                db.execSQL("UPDATE decks SET categoryId = NULL WHERE categoryId IN (SELECT id FROM categories WHERE LOWER(TRIM(name)) = 'uncategorized')")
                db.execSQL("DELETE FROM categories WHERE LOWER(TRIM(name)) = 'uncategorized'")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN categoryId TEXT REFERENCES categories(id) ON DELETE SET NULL")
                db.execSQL("ALTER TABLE cards ADD COLUMN cardType TEXT NOT NULL DEFAULT 'BASIC'")
                db.execSQL("ALTER TABLE cards ADD COLUMN typeMetadataJson TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_categoryId ON cards(categoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_cardType ON cards(cardType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_category_deleted ON cards(categoryId, deletedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_categories_parentCategoryId ON categories(parentCategoryId)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Ensure categories.parentCategoryId exists even on older DBs migrated through v8->v9
                val hasParentCategoryId = db.query("PRAGMA table_info(categories)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    var found = false
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0 && cursor.getString(nameIdx) == "parentCategoryId") {
                            found = true
                            break
                        }
                    }
                    found
                }
                if (!hasParentCategoryId) {
                    db.execSQL("ALTER TABLE categories ADD COLUMN parentCategoryId TEXT")
                }
                db.execSQL("CREATE INDEX IF NOT EXISTS index_categories_parentCategoryId ON categories(parentCategoryId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS diagnostic_assessments (
                        id TEXT NOT NULL PRIMARY KEY,
                        startedAt INTEGER NOT NULL,
                        completedAt INTEGER,
                        status TEXT NOT NULL,
                        currentQuestionIndex INTEGER NOT NULL,
                        totalQuestions INTEGER NOT NULL,
                        correctCount INTEGER NOT NULL,
                        incorrectCount INTEGER NOT NULL,
                        unansweredCount INTEGER NOT NULL,
                        accuracyPercent INTEGER NOT NULL,
                        difficultCount INTEGER NOT NULL,
                        moderateCount INTEGER NOT NULL,
                        neverTakenCount INTEGER NOT NULL,
                        discoveredCategorizedCount INTEGER NOT NULL,
                        discoveredUncategorizedCount INTEGER NOT NULL,
                        totalDurationMs INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_assessments_status ON diagnostic_assessments(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_assessments_completedAt ON diagnostic_assessments(completedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_assessments_startedAt ON diagnostic_assessments(startedAt)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS diagnostic_question_results (
                        id TEXT NOT NULL PRIMARY KEY,
                        assessmentId TEXT NOT NULL,
                        orderIndex INTEGER NOT NULL,
                        cardId TEXT NOT NULL,
                        sourceDeckId TEXT NOT NULL,
                        sourceDeckTitleSnapshot TEXT NOT NULL,
                        questionTextSnapshot TEXT NOT NULL,
                        choicesJsonSnapshot TEXT NOT NULL,
                        correctAnswerSnapshot TEXT NOT NULL,
                        rationaleSnapshot TEXT NOT NULL,
                        selectedAnswer TEXT,
                        isCorrect INTEGER NOT NULL,
                        isUnanswered INTEGER NOT NULL,
                        responseTimeMs INTEGER NOT NULL,
                        classificationSnapshot TEXT NOT NULL,
                        categoryIdSnapshot TEXT,
                        categoryNameSnapshot TEXT,
                        wasPreviouslyAttempted INTEGER NOT NULL,
                        previousDiagnosticAppearances INTEGER NOT NULL,
                        wasAutoCategorized INTEGER NOT NULL,
                        needsManualCategorization INTEGER NOT NULL,
                        questionStartedAt INTEGER,
                        questionDeadlineAt INTEGER,
                        answeredAt INTEGER,
                        FOREIGN KEY(assessmentId) REFERENCES diagnostic_assessments(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_question_results_assessmentId ON diagnostic_question_results(assessmentId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_question_results_cardId ON diagnostic_question_results(cardId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_question_results_sourceDeckId ON diagnostic_question_results(sourceDeckId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_question_results_categoryIdSnapshot ON diagnostic_question_results(categoryIdSnapshot)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_question_results_assessmentId_orderIndex ON diagnostic_question_results(assessmentId, orderIndex)")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deck_notes (
                        id TEXT NOT NULL PRIMARY KEY,
                        deckId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        contentJson TEXT NOT NULL,
                        plainTextPreview TEXT NOT NULL DEFAULT '',
                        contentHash TEXT NOT NULL DEFAULT '',
                        sortOrder INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        deletedAt INTEGER,
                        FOREIGN KEY(deckId) REFERENCES decks(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_deck_notes_deckId ON deck_notes(deckId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_deck_notes_deckId_deletedAt ON deck_notes(deckId, deletedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_deck_notes_contentHash ON deck_notes(contentHash)")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cram_sessions (
                        id TEXT NOT NULL PRIMARY KEY,
                        deckId TEXT NOT NULL,
                        difficultyFilterKey TEXT NOT NULL DEFAULT 'ALL',
                        cardFilterKey TEXT NOT NULL DEFAULT 'MCQ',
                        status TEXT NOT NULL,
                        currentIndex INTEGER NOT NULL DEFAULT 0,
                        totalQuestions INTEGER NOT NULL DEFAULT 0,
                        evaluatedCount INTEGER NOT NULL DEFAULT 0,
                        correctCount INTEGER NOT NULL DEFAULT 0,
                        wrongCount INTEGER NOT NULL DEFAULT 0,
                        scoreOutOf100 INTEGER NOT NULL DEFAULT 0,
                        accuracyPercent INTEGER NOT NULL DEFAULT 0,
                        cardIdsOrderJson TEXT NOT NULL DEFAULT '[]',
                        startedAt INTEGER NOT NULL,
                        completedAt INTEGER,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(deckId) REFERENCES decks(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cram_sessions_deckId ON cram_sessions(deckId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cram_sessions_status ON cram_sessions(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cram_sessions_completedAt ON cram_sessions(completedAt)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_cram_sessions_deckId_difficultyFilterKey_cardFilterKey_status " +
                        "ON cram_sessions(deckId, difficultyFilterKey, cardFilterKey, status)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cram_question_states (
                        id TEXT NOT NULL PRIMARY KEY,
                        sessionId TEXT NOT NULL,
                        cardId TEXT NOT NULL,
                        orderIndex INTEGER NOT NULL DEFAULT 0,
                        selectedChoiceLabel TEXT,
                        isRationaleRevealed INTEGER NOT NULL DEFAULT 0,
                        evaluation TEXT,
                        evaluatedAt INTEGER,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(sessionId) REFERENCES cram_sessions(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cram_question_states_sessionId ON cram_question_states(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cram_question_states_cardId ON cram_question_states(cardId)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_cram_question_states_sessionId_cardId " +
                        "ON cram_question_states(sessionId, cardId)"
                )
            }
        }

        private fun seedDefaultFsrsParameterSet(db: SupportSQLiteDatabase) {
            db.execSQL(
                "INSERT OR IGNORE INTO fsrs_parameter_sets " +
                    "(parameterSetId, schedulerVersion, algorithmName, parameters, source, createdAt, activatedAt, isActive) " +
                    "VALUES ('default_fsrs6_v1', 'FSRS-6-v1', 'FSRS-6', " +
                    "'${FsrsParameterSetEntity.DEFAULT_PARAMETERS_JSON}', " +
                    "'DEFAULT', strftime('%s','now') * 1000, strftime('%s','now') * 1000, 1)"
            )
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE review_history ADD COLUMN reviewType TEXT NOT NULL DEFAULT 'SCHEDULED'")
                db.execSQL("ALTER TABLE review_history ADD COLUMN schedulerVersion TEXT NOT NULL DEFAULT 'FSRS-6-v1'")
                db.execSQL("ALTER TABLE review_history ADD COLUMN parameterSetId TEXT NOT NULL DEFAULT 'default_fsrs6_v1'")
                db.execSQL("UPDATE review_history SET reviewType = 'SCHEDULED' WHERE UPPER(TRIM(reviewType)) = 'RECALL'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS fsrs_parameter_sets (
                        parameterSetId TEXT NOT NULL PRIMARY KEY,
                        schedulerVersion TEXT NOT NULL,
                        algorithmName TEXT NOT NULL,
                        parameters TEXT NOT NULL,
                        source TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        activatedAt INTEGER,
                        isActive INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_fsrs_parameter_sets_isActive ON fsrs_parameter_sets(isActive)")
                seedDefaultFsrsParameterSet(db)
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN level TEXT NOT NULL DEFAULT 'GENERAL'")
                db.execSQL("ALTER TABLE decks ADD COLUMN programCategoryId TEXT")
                db.execSQL("ALTER TABLE decks ADD COLUMN courseCategoryId TEXT")
                db.execSQL("ALTER TABLE decks ADD COLUMN topicCategoryId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decks_programCategoryId ON decks(programCategoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decks_courseCategoryId ON decks(courseCategoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decks_topicCategoryId ON decks(topicCategoryId)")
                db.execSQL("ALTER TABLE cram_question_states ADD COLUMN isSkipped INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sync_record_state (
                        entityType TEXT NOT NULL,
                        entityId TEXT NOT NULL,
                        baseUpdatedAt INTEGER NOT NULL DEFAULT 0,
                        baseDeletedAt INTEGER,
                        baseContentHash TEXT NOT NULL DEFAULT '',
                        lastSyncedAt INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(entityType, entityId)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_record_state_entityType ON sync_record_state(entityType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_record_state_lastSyncedAt ON sync_record_state(lastSyncedAt)")
            }
        }

        private val DEFAULT_SEED_CALLBACK = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                seedDefaultFsrsParameterSet(db)
            }
        }

        fun getInstance(context: Context): RushDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RushDatabase::class.java,
                    "rush_flashcards.db"
                )
                    .addMigrations(
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15
                    )
                    .addCallback(DEFAULT_SEED_CALLBACK)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

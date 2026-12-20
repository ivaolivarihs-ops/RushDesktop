package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentEntity
import com.rush.flashcards.data.local.entity.DiagnosticQuestionResultEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DiagnosticDao {
    @Query("SELECT * FROM diagnostic_assessments WHERE status = 'COMPLETED' ORDER BY completedAt DESC, startedAt DESC")
    fun observeCompletedAssessments(): Flow<List<DiagnosticAssessmentEntity>>

    @Query("SELECT * FROM diagnostic_assessments WHERE status = 'COMPLETED' ORDER BY completedAt DESC, startedAt DESC")
    suspend fun getCompletedAssessmentsOnce(): List<DiagnosticAssessmentEntity>

    @Query("SELECT MAX(completedAt) FROM diagnostic_assessments WHERE status = 'COMPLETED'")
    fun observeLatestCompletedAt(): Flow<Long?>

    @Query("SELECT MAX(completedAt) FROM diagnostic_assessments WHERE status = 'COMPLETED'")
    suspend fun getLatestCompletedAtOnce(): Long?

    @Query("SELECT * FROM diagnostic_assessments WHERE status = 'IN_PROGRESS' ORDER BY startedAt DESC LIMIT 1")
    fun observeInProgressAssessment(): Flow<DiagnosticAssessmentEntity?>

    @Query("SELECT * FROM diagnostic_assessments WHERE status = 'IN_PROGRESS' ORDER BY startedAt DESC LIMIT 1")
    suspend fun getInProgressAssessmentOnce(): DiagnosticAssessmentEntity?

    @Query("SELECT * FROM diagnostic_assessments WHERE id = :id")
    suspend fun getAssessmentById(id: String): DiagnosticAssessmentEntity?

    @Query("SELECT * FROM diagnostic_assessments ORDER BY startedAt DESC")
    suspend fun getAllAssessmentsOnce(): List<DiagnosticAssessmentEntity>

    @Query("SELECT * FROM diagnostic_question_results WHERE assessmentId = :assessmentId ORDER BY orderIndex ASC")
    fun observeQuestionResultsForAssessment(assessmentId: String): Flow<List<DiagnosticQuestionResultEntity>>

    @Query("SELECT * FROM diagnostic_question_results WHERE assessmentId = :assessmentId ORDER BY orderIndex ASC")
    suspend fun getQuestionResultsForAssessmentOnce(assessmentId: String): List<DiagnosticQuestionResultEntity>

    @Query("SELECT * FROM diagnostic_question_results ORDER BY assessmentId ASC, orderIndex ASC")
    suspend fun getAllQuestionResultsOnce(): List<DiagnosticQuestionResultEntity>

    @Query("""
        SELECT r.*
        FROM diagnostic_question_results r
        INNER JOIN diagnostic_assessments a ON a.id = r.assessmentId
        WHERE a.status = 'COMPLETED'
        ORDER BY a.completedAt DESC, r.orderIndex ASC
    """)
    suspend fun getCompletedQuestionResultsOnce(): List<DiagnosticQuestionResultEntity>

    @Query("SELECT * FROM diagnostic_question_results WHERE id = :id")
    suspend fun getQuestionResultById(id: String): DiagnosticQuestionResultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssessment(assessment: DiagnosticAssessmentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssessments(assessments: List<DiagnosticAssessmentEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAssessments(assessments: List<DiagnosticAssessmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestionResult(result: DiagnosticQuestionResultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestionResults(results: List<DiagnosticQuestionResultEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreQuestionResults(results: List<DiagnosticQuestionResultEntity>)

    @Query("UPDATE diagnostic_question_results SET categoryIdSnapshot = :categoryId, categoryNameSnapshot = :categoryName, needsManualCategorization = 0 WHERE cardId = :cardId AND assessmentId = :assessmentId")
    suspend fun updateQuestionResultCategoryForCard(
        assessmentId: String,
        cardId: String,
        categoryId: String,
        categoryName: String
    )

    @Query("DELETE FROM diagnostic_question_results")
    suspend fun deleteAllQuestionResults()

    @Query("DELETE FROM diagnostic_assessments")
    suspend fun deleteAllAssessments()
}

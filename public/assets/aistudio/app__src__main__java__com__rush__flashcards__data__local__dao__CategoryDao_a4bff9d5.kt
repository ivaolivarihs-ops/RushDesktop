package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL AND level = :level ORDER BY sortOrder ASC, name ASC")
    fun observeByLevel(level: CategoryLevel): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllOnce(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL AND level = :level ORDER BY sortOrder ASC, name ASC")
    suspend fun getByLevelOnce(level: CategoryLevel): List<CategoryEntity>

    @Query(
        """
        SELECT * FROM categories
        WHERE deletedAt IS NULL
          AND parentCategoryId = :courseId
          AND (level = 'TOPIC' OR level = 'GENERAL')
        ORDER BY sortOrder ASC, name ASC
        """
    )
    fun observeTopicsByCourse(courseId: String): Flow<List<CategoryEntity>>

    @Query(
        """
        SELECT * FROM categories
        WHERE deletedAt IS NULL
          AND parentCategoryId = :courseId
          AND (level = 'TOPIC' OR level = 'GENERAL')
        ORDER BY sortOrder ASC, name ASC
        """
    )
    suspend fun getTopicsByCourseOnce(courseId: String): List<CategoryEntity>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllIncludingDeletedOnce(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL AND name LIKE '%' || :query || '%' ORDER BY name ASC")
    suspend fun search(query: String): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(categories: List<CategoryEntity>)

    @Update
    suspend fun updateAll(categories: List<CategoryEntity>)

    @Query("UPDATE categories SET name = :name, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, name: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE categories SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: String, deletedAt: Long?)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun permanentlyDelete(id: String)

    @Query("DELETE FROM categories WHERE deletedAt IS NOT NULL")
    suspend fun permanentlyDeleteAllTrashed(): Int

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

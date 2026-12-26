package com.mahanoriginal.lecturescribe.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE id = :id")
    suspend fun getById(id: Long): CourseEntity?

    @Query("SELECT * FROM courses WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getByName(name: String): CourseEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(course: CourseEntity): Long

    @Update
    suspend fun update(course: CourseEntity)

    @Query("UPDATE courses SET custom_vocabulary = :vocab WHERE id = :courseId")
    suspend fun updateVocabulary(courseId: Long, vocab: String)
}

@Dao
interface SessionDao {
    @Transaction
    @Query("SELECT * FROM sessions ORDER BY session_date DESC, created_at DESC")
    fun observeAllWithCourse(): Flow<List<SessionWithCourse>>

    @Transaction
    @Query("SELECT * FROM sessions WHERE id = :id")
    fun observeByIdWithCourse(id: Long): Flow<SessionWithCourse?>

    @Transaction
    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getByIdWithCourse(id: Long): SessionWithCourse?

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getById(id: Long): SessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SessionEntity): Long

    @Update
    suspend fun update(session: SessionEntity)

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        "UPDATE sessions SET status = :status, error_message = :errorMessage, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateStatus(id: Long, status: String, errorMessage: String?, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE sessions SET interaction_id = :interactionId, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateInteractionId(id: Long, interactionId: String?, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE sessions SET uploaded_file_uri = :uploadedFileUri, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateUploadedFileUri(id: Long, uploadedFileUri: String?, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE sessions SET session_date = :sessionDate, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateSessionDate(id: Long, sessionDate: String, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE sessions SET transcript = :transcript, word_annotations_json = :wordsJson, interaction_id = NULL, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun saveTranscript(id: Long, transcript: String, wordsJson: String?, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE sessions SET summary = :summary, study_json = :studyJson, status = 'DONE', error_message = NULL, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun saveSummaryAndComplete(id: Long, summary: String, studyJson: String?, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE sessions SET status = 'INTERRUPTED', error_message = :reason, updated_at = :updatedAt " +
            "WHERE status IN ('QUEUED', 'EXTRACTING', 'UPLOADING', 'TRANSCRIBING', 'SUMMARIZING')"
    )
    suspend fun markOrphanedActiveAsInterrupted(reason: String, updatedAt: Long = System.currentTimeMillis())
}

@Dao
interface FlashcardStateDao {
    @Query("SELECT * FROM flashcard_states WHERE session_id = :sessionId ORDER BY card_index ASC")
    fun observeForSession(sessionId: Long): Flow<List<FlashcardStateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: FlashcardStateEntity)

    @Query("DELETE FROM flashcard_states WHERE session_id = :sessionId")
    suspend fun clearForSession(sessionId: Long)
}

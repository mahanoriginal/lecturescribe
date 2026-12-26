package com.mahanoriginal.lecturescribe.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "courses",
    indices = [Index(value = ["name"], unique = true)]
)
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    @ColumnInfo(name = "custom_vocabulary") val customVocabulary: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sessions",
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["course_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["course_id"]),
        Index(value = ["session_date"]),
        Index(value = ["created_at"])
    ]
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "course_id") val courseId: Long,
    val title: String,
    @ColumnInfo(name = "session_date") val sessionDate: String, // ISO yyyy-MM-dd
    @ColumnInfo(name = "duration_ms") val durationMs: Long = 0L,
    val status: String, // SessionStatus.name
    @ColumnInfo(name = "source_uri") val sourceUri: String,
    @ColumnInfo(name = "source_mime_type") val sourceMimeType: String = "audio/mpeg",
    @ColumnInfo(name = "interaction_id") val interactionId: String? = null,
    @ColumnInfo(name = "uploaded_file_uri") val uploadedFileUri: String? = null,
    @ColumnInfo(name = "language_hint") val languageHint: String = "FA_EN",
    @ColumnInfo(name = "summarize_after") val summarizeAfter: Boolean = true,
    val transcript: String? = null,
    @ColumnInfo(name = "word_annotations_json") val wordAnnotationsJson: String? = null,
    val summary: String? = null,
    @ColumnInfo(name = "study_json") val studyJson: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "flashcard_states",
    primaryKeys = ["session_id", "card_index"],
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["session_id"])]
)
data class FlashcardStateEntity(
    @ColumnInfo(name = "session_id") val sessionId: Long,
    @ColumnInfo(name = "card_index") val cardIndex: Int,
    val status: String, // FlashcardStatus.name
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

data class SessionWithCourse(
    @Embedded val session: SessionEntity,
    @Relation(
        parentColumn = "course_id",
        entityColumn = "id"
    )
    val course: CourseEntity
)

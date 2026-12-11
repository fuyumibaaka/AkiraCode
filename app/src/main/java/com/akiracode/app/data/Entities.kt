package com.akiracode.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "agent_sessions")
data class AgentSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val workspacePath: String,
    val modelOverride: String? = null,
    val status: String = AgentStatus.IDLE.name,
    val statusDetail: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = AgentSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val role: String, // "user", "assistant", "tool", "system"
    val content: String,
    val toolCallsJson: String? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val attachmentsJson: String? = null,
    val modelUsed: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "artifacts",
    foreignKeys = [
        ForeignKey(
            entity = AgentSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ArtifactEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val title: String,
    val type: String, // PLAN, DIFF, SCREENSHOT, NOTE
    val content: String, // Markdown/diff text or image file path for SCREENSHOT
    val summary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "artifact_comments",
    foreignKeys = [
        ForeignKey(
            entity = ArtifactEntity::class,
            parentColumns = ["id"],
            childColumns = ["artifactId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("artifactId")]
)
data class ArtifactCommentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val artifactId: String,
    val sessionId: String,
    val comment: String,
    val resolved: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

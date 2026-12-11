package com.akiracode.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentSessionDao {
    @Query("SELECT * FROM agent_sessions ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<AgentSessionEntity>>

    @Query("SELECT * FROM agent_sessions WHERE id = :id")
    suspend fun getById(id: String): AgentSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: AgentSessionEntity)

    @Query("UPDATE agent_sessions SET status = :status, statusDetail = :detail, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, detail: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE agent_sessions SET modelOverride = :modelOverride, updatedAt = :now WHERE id = :id")
    suspend fun updateModelOverride(id: String, modelOverride: String?, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM agent_sessions WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY id ASC")
    fun observeBySession(sessionId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY id ASC")
    suspend fun getBySession(sessionId: String): List<ChatMessageEntity>

    @Insert
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearSession(sessionId: String)
}

@Dao
interface ArtifactDao {
    @Query("SELECT * FROM artifacts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ArtifactEntity>>

    @Query("SELECT * FROM artifacts WHERE sessionId = :sessionId ORDER BY updatedAt DESC")
    fun observeBySession(sessionId: String): Flow<List<ArtifactEntity>>

    @Query("SELECT * FROM artifacts WHERE id = :id")
    suspend fun getById(id: String): ArtifactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(artifact: ArtifactEntity)

    @Query("DELETE FROM artifacts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ArtifactCommentDao {
    @Query("SELECT * FROM artifact_comments WHERE artifactId = :artifactId ORDER BY createdAt ASC")
    fun observeByArtifact(artifactId: String): Flow<List<ArtifactCommentEntity>>

    @Insert
    suspend fun insert(comment: ArtifactCommentEntity): Long

    @Query("UPDATE artifact_comments SET resolved = 1 WHERE id = :id")
    suspend fun markResolved(id: Long)
}

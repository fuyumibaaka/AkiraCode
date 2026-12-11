package com.akiracode.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AgentSessionEntity::class,
        ChatMessageEntity::class,
        ArtifactEntity::class,
        ArtifactCommentEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AkiraDatabase : RoomDatabase() {
    abstract fun sessionDao(): AgentSessionDao
    abstract fun messageDao(): ChatMessageDao
    abstract fun artifactDao(): ArtifactDao
    abstract fun artifactCommentDao(): ArtifactCommentDao

    companion object {
        fun build(context: Context): AkiraDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AkiraDatabase::class.java,
                "akiracode.db"
            ).fallbackToDestructiveMigration().build()
        }
    }
}

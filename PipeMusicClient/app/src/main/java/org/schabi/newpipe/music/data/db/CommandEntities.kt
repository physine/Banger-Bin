package org.schabi.newpipe.music.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * One parsed/attempted natural-language command. Raw text and the plan JSON stay independent so
 * recent commands can be replayed or inspected without changing the engine.
 */
@Entity(
    tableName = "command_history",
    indices = [Index("timestamp")]
)
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawText: String,
    val transcriptSource: String,
    val planJson: String,
    val executed: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface CommandHistoryDao {

    @Query("SELECT * FROM command_history ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CommandHistoryEntity>>

    @Query("SELECT * FROM command_history ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<CommandHistoryEntity>

    @Insert
    suspend fun insert(entry: CommandHistoryEntity): Long

    @Query("UPDATE command_history SET executed = 1 WHERE id = :id")
    suspend fun markExecuted(id: Long)

    @Query("DELETE FROM command_history")
    suspend fun clear()
}

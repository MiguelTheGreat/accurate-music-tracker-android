package com.musictracker.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncPeerDao {
    @Query("SELECT * FROM sync_peers ORDER BY last_synced_at_epoch DESC, device_name ASC")
    fun observePeers(): Flow<List<SyncPeerEntity>>

    @Query("SELECT * FROM sync_peers ORDER BY last_synced_at_epoch DESC, device_name ASC")
    suspend fun getAll(): List<SyncPeerEntity>

    @Query("SELECT * FROM sync_peers WHERE device_id = :deviceId LIMIT 1")
    suspend fun getById(deviceId: String): SyncPeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(peer: SyncPeerEntity)

    @Query("DELETE FROM sync_peers WHERE device_id = :deviceId")
    suspend fun deleteById(deviceId: String)
}

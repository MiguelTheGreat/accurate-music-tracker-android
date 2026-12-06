package com.musictracker.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sync_peers")
data class SyncPeerEntity(
    @PrimaryKey
    @ColumnInfo(name = "device_id")
    val deviceId: String,

    @ColumnInfo(name = "device_name")
    val deviceName: String,

    @ColumnInfo(name = "secret_base64")
    val secretBase64: String,

    @ColumnInfo(name = "last_host")
    val lastHost: String,

    @ColumnInfo(name = "last_port")
    val lastPort: Int,

    @ColumnInfo(name = "manual_host_override")
    val manualHostOverride: String? = null,

    @ColumnInfo(name = "manual_port_override")
    val manualPortOverride: Int? = null,

    @ColumnInfo(name = "last_sync_cursor_epoch")
    val lastSyncCursorEpoch: Long = 0L,

    @ColumnInfo(name = "last_synced_at_epoch")
    val lastSyncedAtEpoch: Long = 0L,

    @ColumnInfo(name = "auto_sync_on_wifi")
    val autoSyncOnWifi: Boolean = true
)

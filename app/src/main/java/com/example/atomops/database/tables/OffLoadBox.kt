package com.example.atomops.database.tables

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One box of a removed CN that must come off the truck (offload).
 * Scans are kept here, so a user who scans some boxes, leaves and comes back
 * still sees them scanned.
 */
@Entity(
    tableName = "OffLoadBox",
    indices = [Index(value = ["trip_id", "boxCode"], unique = true)]
)
data class OffLoadBox(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    @ColumnInfo(name = "trip_id")
    val tripId: String,
    val docketNo: String,
    val manifestNo: String = "",
    val boxCode: String,
    val isScan: Boolean = false,          // scanned on this phone (or ALREADY_SCANNED from the boxes query)
    val eventid: String = "",             // scan id from /scans/bulk (publicEventId) or lastMovement.scanEventId
    val clientRef: String,                // created once per box, keeps /scans/bulk resends safe
    val scannedAt: String = "",
    val offloaded: Boolean = false,       // server says the box is off the truck
    val scanAction: String = "SCAN",      // SCAN / ALREADY_SCANNED / NOT_HERE / NOT_SCANNABLE
    val note: String = ""                 // reason a box can't be scanned or was rejected
)

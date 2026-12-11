package com.example.atomops.database.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.atomops.database.tables.OffLoadBox

@Dao
interface OffLoadBoxDao {

    /** New box only: an existing row (with its scan) is left as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNew(box: OffLoadBox): Long

    @Query("SELECT * FROM OffLoadBox WHERE trip_id = :tripId ORDER BY docketNo, boxCode")
    suspend fun getByTrip(tripId: String): List<OffLoadBox>

    @Query("SELECT * FROM OffLoadBox WHERE trip_id = :tripId AND UPPER(boxCode) = UPPER(:boxCode) LIMIT 1")
    suspend fun getBox(tripId: String, boxCode: String): OffLoadBox?

    /** Server state from O1. */
    @Query("UPDATE OffLoadBox SET offloaded = :offloaded, docketNo = :docketNo, manifestNo = :manifestNo WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun updateFromServer(tripId: String, boxCode: String, docketNo: String, manifestNo: String, offloaded: Boolean): Int

    /** Boxes query result (scanAction + note). */
    @Query("UPDATE OffLoadBox SET scanAction = :scanAction, note = :note WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun updateScanAction(tripId: String, boxCode: String, scanAction: String, note: String): Int

    /** ALREADY_SCANNED: ticked, reuse lastMovement.scanEventId. */
    @Query("UPDATE OffLoadBox SET isScan = 1, eventid = :eventId, scanAction = 'ALREADY_SCANNED', note = '' WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun markAlreadyScanned(tripId: String, boxCode: String, eventId: String): Int

    /** Operator scanned the box. Only a box that is not off and not scanned yet. */
    @Query("UPDATE OffLoadBox SET isScan = 1, scannedAt = :scannedAt, note = '' WHERE trip_id = :tripId AND UPPER(boxCode) = UPPER(:boxCode) AND isScan = 0 AND offloaded = 0")
    suspend fun markScanned(tripId: String, boxCode: String, scannedAt: String): Int

    /** /scans/bulk answered APPLIED / APPLIED_IDEMPOTENT. */
    @Query("UPDATE OffLoadBox SET eventid = :eventId WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun updateEventId(tripId: String, boxCode: String, eventId: String): Int

    /** O2 answered OFFLOADED / ALREADY_OFFLOADED. */
    @Query("UPDATE OffLoadBox SET offloaded = 1, note = '' WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun markOffloaded(tripId: String, boxCode: String): Int

    /** Rejected: scan must be done again (clearScan) or just show the reason. */
    @Query("UPDATE OffLoadBox SET isScan = 0, eventid = '', note = :note WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun clearScan(tripId: String, boxCode: String, note: String): Int

    @Query("UPDATE OffLoadBox SET note = :note WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun updateNote(tripId: String, boxCode: String, note: String): Int

    /** Scanned, not off yet, no scan id: these go to /scans/bulk. */
    @Query("SELECT * FROM OffLoadBox WHERE trip_id = :tripId AND isScan = 1 AND offloaded = 0 AND eventid = ''")
    suspend fun getNeedEventId(tripId: String): List<OffLoadBox>

    /** Scanned, not off yet, with a scan id: these go to offload/boxes/bulk. */
    @Query("SELECT * FROM OffLoadBox WHERE trip_id = :tripId AND isScan = 1 AND offloaded = 0 AND eventid != ''")
    suspend fun getReadyToOffload(tripId: String): List<OffLoadBox>

    /** A box no longer in O1 (CN put back on the trip by the planner). */
    @Query("DELETE FROM OffLoadBox WHERE trip_id = :tripId AND boxCode = :boxCode")
    suspend fun deleteBox(tripId: String, boxCode: String): Int

    @Query("DELETE FROM OffLoadBox WHERE trip_id = :tripId")
    suspend fun deleteByTrip(tripId: String): Int

    @Query("DELETE FROM OffLoadBox")
        suspend fun deleteAll()
}

package com.example.atomops.models.offload

// ---------- O1: GET /trips/{tripNo}/offload?branch= ----------

data class OffloadResp(
    val data: OffloadData? = null,
    val message: String? = null,
    val status: String? = null
)

data class OffloadData(
    val tripNo: String? = null,
    val branch: String? = null,
    val status: String? = null,              // OFFLOADING / COMPLETED
    val scan: OffloadScan? = null,           // values to use in boxes query + scans/bulk
    val boxesTotal: Int? = null,
    val boxesOffloaded: Int? = null,
    val boxesPending: Int? = null,
    val vehicleNo: String? = null,           // shown in the subtitle if the server sends it
    val dockets: List<OffloadDocket>? = null
)

data class OffloadScan(
    val eventType: String? = null,           // IN_SCAN
    val scanStage: String? = null,           // UNLOAD
    val branchCode: String? = null
)

data class OffloadDocket(
    val docketNo: String? = null,
    val manifestNo: String? = null,
    val customerName: String? = null,        // optional, shown if present
    val boxesTotal: Int? = null,
    val boxesOffloaded: Int? = null,
    val boxes: List<OffloadBox>? = null
)

data class OffloadBox(
    val boxCode: String? = null,
    val offloaded: Boolean? = null
)

// ---------- O2: POST /trips/{tripNo}/offload/boxes/bulk ----------

data class OffloadBulkReq(
    val branch: String,
    val items: List<OffloadItem>
)

data class OffloadItem(
    val docketNo: String,
    val boxCode: String,
    val scanEventId: String
)

data class OffloadBulkResp(
    val data: OffloadBulkData? = null,
    val message: String? = null,
    val status: String? = null
)

data class OffloadBulkData(
    val completed: Boolean? = null,          // true = last box is off, CNs removed, dock given back
    val results: List<OffloadResult>? = null
)

data class OffloadResult(
    val boxCode: String? = null,
    val scanEventId: String? = null,
    val outcome: String? = null,             // OFFLOADED / ALREADY_OFFLOADED / REJECTED / ERROR
    val errorCode: String? = null,
    val message: String? = null
)

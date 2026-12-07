package com.example.atomops.models.safetykit


// ---------- M1: GET /trips/{tripNo}/safety-kit?branch= ----------

data class SafetyKitResp(
    val data: SafetyKit? = null,
    val message: String? = null,
    val status: String? = null
)

data class SafetyKit(
    val checkId: Long? = null,
    val tripNo: String? = null,
    val vehicleNo: String? = null,
    val stage: String? = null,        // START / END
    val branch: String? = null,
    val status: String? = null,       // PENDING / COMPLETE / SHORT / NOT_REQUIRED
    val finished: Boolean? = null,
    val items: List<SafetyKitItem>? = null
)

data class SafetyKitItem(
    val deviceType: String? = null,   // SEPARATOR_SHEET / RATCHET_BELT / CARGO_NET
    val label: String? = null,
    val expected: Int? = null,
    val scanned: Int? = null,
    val missing: Int? = null,
    val serials: List<SafetyKitSerial>? = null
)

data class SafetyKitSerial(
    val serialNo: String? = null,
    val model: String? = null,
    val status: String? = null        // EXPECTED / SCANNED / MISSING
)

// ---------- M2: POST /trips/{tripNo}/safety-kit/finish ----------

data class SafetyKitFinishReq(
    val checkId: Long,
    val branch: String,
    val stage: String,
    val scans: List<SafetyKitScan>   // send [] when nothing was scanned
)

data class SafetyKitScan(
    val serialNo: String,
    val deviceType: String? = null   // only needed when a serial is on two item types; null is left out by Gson
)

data class SafetyKitFinishResp(
    val data: SafetyKitFinishData? = null,
    val message: String? = null,
    val status: String? = null
)

data class SafetyKitFinishData(
    val alreadyFinished: Boolean? = null,
    val kit: SafetyKit? = null
)
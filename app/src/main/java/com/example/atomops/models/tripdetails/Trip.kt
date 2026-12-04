package com.example.atomops.models.tripdetails

data class Trip(
    val boxCount: Int,
    val createdAt: String,
    val createdBy: String,
    val currentDockNo: Any,
    val destinationBranch: String,
    val digitalLock: Boolean,
    val docketCount: Int,
    val gpsStatus: String,
    val manifestCount: Int,
    val priority: String,
    val routeCode: String,
    val routeDistanceKm: Double,
    val routeType: String,
    val sourceBranch: String,
    val status: String,
    val statusChangedAt: String,
    val totalWeightKg: Double,
    val tripNo: String,
    val utilizationPercent: Double,
    val vehicleBodyType: String,
    val vehicleCapacityKg: Double,
    val vehicleNo: String,
    val vehicleOwnership: String,
    val vehicleType: String,
    val vendorCode: Any
)
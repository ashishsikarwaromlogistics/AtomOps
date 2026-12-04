package com.example.atomops.models.tripdetails

data class Vehicle(
    val bodyType: String,
    val capacityKg: Double,
    val digitalLock: Boolean,
    val gpsStatus: String,
    val ownership: String,
    val vehicleNo: String,
    val vehicleType: String,
    val vendorCode: Any
)
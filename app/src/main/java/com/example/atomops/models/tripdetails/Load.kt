package com.example.atomops.models.tripdetails

data class Load(
    val boxCount: Int,
    val docketCount: Int,
    val manifestCount: Int,
    val totalWeightKg: Double,
    val utilizationPercent: Double
)
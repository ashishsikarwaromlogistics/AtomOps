package com.example.atomops.models.tripdetails

data class Docket(
    val agingHours: Int,
    val boxes: Int,
    val docketNo: String,
    val documentNotReceivedAt: Any,
    val documentNotReceivedBy: Any,
    val documentReceipt: Any,
    val documentReceivedAt: Any,
    val documentReceivedBy: Any,
    val documentStatus: String,
    val fragile: Boolean,
    val liquidOil: Boolean,
    val missingMarkedAt: Any,
    val missingMarkedBy: Any,
    val serviceMode: String,
    val weightCheckRequired: Boolean,
    val weightKg: Double
)
package com.example.atomops.models.document

data class Loading(
    val destinationBranch: String,
    val dockets: List<Docket>,
    val manifestNo: String,
    val manifestStatus: String,
    val missing: Int,
    val pending: Int,
    val scanned: Int,
    val total: Int
)